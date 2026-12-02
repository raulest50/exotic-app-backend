package exotic.app.planta.service.produccion;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import exotic.app.planta.model.producto.SemiTerminado;
import exotic.app.planta.model.producto.dto.manufacturing.ProductoManufacturingDTO;
import exotic.app.planta.model.produccion.EstadoMpsSemanal;
import exotic.app.planta.model.produccion.EstadoMpsSemanalItem;
import exotic.app.planta.model.produccion.dto.MpsFabricacionProgramacionDTOs.*;
import exotic.app.planta.model.produccion.fabricacion.*;
import exotic.app.planta.model.users.User;
import exotic.app.planta.repo.producto.SemiTerminadoRepo;
import exotic.app.planta.repo.produccion.fabricacion.*;
import exotic.app.planta.service.master.configs.MasterDirectiveService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.*;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Reglas de planificación; los mocks no acreditan rollback ni bloqueos reales de PostgreSQL. */
@ExtendWith(MockitoExtension.class)
class MpsFabricacionProgramacionServiceTest {
    private static final LocalDate WEEK = LocalDate.of(2026, 12, 7);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-06T12:00:00Z"), ZoneOffset.UTC);
    @Mock private MpsFabricacionSemanalRepo programaRepo;
    @Mock private MpsFabricacionItemRepo itemRepo;
    @Mock private MpsFabricacionDetalleRepo detalleRepo;
    @Mock private SemiTerminadoRepo semiRepo;
    @Mock private OrdenFabricacionRepo ordenRepo;
    @Mock private OrdenFabricacionService ordenService;
    @Mock private MpsFabricacionService programaService;
    @Mock private MasterDirectiveService directivas;
    @Mock private EntityManager em;
    private MpsFabricacionProgramacionService service;
    private MpsFabricacionSemanal programa;
    private SemiTerminado semi;
    private User actor;

    @BeforeEach
    void preparar() {
        service = new MpsFabricacionProgramacionService(programaRepo, itemRepo, detalleRepo, semiRepo,
                ordenRepo, ordenService, programaService, directivas, CLOCK);
        ReflectionTestUtils.setField(service, "entityManager", em);
        programa = new MpsFabricacionSemanal();
        programa.setId(1L); programa.setVersion(7L); programa.setWeekStartDate(WEEK);
        programa.setModeloProgramacion(ModeloMpsFabricacion.LOTES_ENTREGA);
        semi = new SemiTerminado(); semi.setProductoId("S1"); semi.setNombre("Base nominal");
        semi.setTipoUnidades("KG"); semi.setRequiereOrdenFabricacion(true); semi.setPrefijoLote("BN");
        semi.setLoteSize(new BigDecimal("2.5000")); semi.setTiempoDiasFabricacion(1);
        actor = new User(); actor.setUsername("planificador");
        lenient().when(programaRepo.findByWeekForUpdate(WEEK)).thenReturn(Optional.of(programa));
        lenient().when(semiRepo.findByIdForMpsUpdate("S1")).thenReturn(Optional.of(semi));
        AtomicLong ids = new AtomicLong(1000);
        lenient().when(itemRepo.saveAndFlush(any())).thenAnswer(invocation -> {
            MpsFabricacionItem item = invocation.getArgument(0); item.setId(ids.incrementAndGet()); return item;
        });
        lenient().when(detalleRepo.saveAndFlush(any())).thenAnswer(invocation -> {
            MpsFabricacionDetalle detalle = invocation.getArgument(0); detalle.setId(ids.incrementAndGet()); return detalle;
        });
    }

    @Test
    void tresLotesNominalesConservanIdentidadesCantidadExactaYInicioDomingoAnterior() {
        service.guardar(WEEK, solicitud(item(null, 3)), actor);
        assertEquals(1, programa.getItems().size());
        MpsFabricacionItem item = programa.getItems().getFirst();
        assertEquals(new BigDecimal("7.5000"), item.getCantidadTotal());
        assertEquals(3, item.getNumeroLotes());
        assertEquals(List.of(1, 2, 3), item.getLotes().stream().map(MpsFabricacionDetalle::getLoteOrdinal).toList());
        assertEquals(3, item.getLotes().stream().map(MpsFabricacionDetalle::getId).distinct().count());
        for (MpsFabricacionDetalle lote : item.getLotes()) {
            assertEquals(new BigDecimal("2.5000"), lote.getCantidad());
            assertEquals(WEEK.minusDays(1).atStartOfDay(), lote.getFechaInicio());
            assertEquals(WEEK.atStartOfDay(), lote.getFechaFinal());
            assertSame(programa, lote.getMps()); assertSame(item, lote.getItem());
        }
        verify(ordenService, never()).crearDesdeMps(any(), any());
        verify(programaService).actualizar(programa, actor, true);
    }

    @Test
    void plazoCeroEsValidoYNoSeConfundeConFaltaDeConfiguracion() {
        semi.setTiempoDiasFabricacion(0);
        ItemRequest request = item(null, 1); request.setTiempoDiasFabricacionEsperado(0);
        service.guardar(WEEK, solicitud(request), actor);
        assertEquals(WEEK.atStartOfDay(), programa.getDetalles().getFirst().getFechaInicio());
    }

    @Test
    void plazoAusenteBloqueaPlanificacionAntesDePersistirTandas() {
        semi.setTiempoDiasFabricacion(null);
        assertThrows(IllegalArgumentException.class, () -> service.guardar(WEEK, solicitud(item(null, 1)), actor));
        verify(detalleRepo, never()).saveAndFlush(any());
        assertTrue(programa.getItems().isEmpty());
    }

    @Test
    void nominalAusenteBloqueaPlanificacion() {
        semi.setLoteSize(null);
        assertThrows(IllegalArgumentException.class, () -> service.guardar(WEEK, solicitud(item(null, 1)), actor));
        verify(detalleRepo, never()).saveAndFlush(any());
    }

    @Test
    void catalogoCambiadoDesdePickerProduceConflictoSinRecalcularSilenciosamente() {
        semi.setLoteSize(new BigDecimal("3.0000"));
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.guardar(WEEK, solicitud(item(null, 3)), actor));
        assertEquals(409, error.getStatusCode().value());
        assertTrue(programa.getItems().isEmpty());
        verify(detalleRepo, never()).saveAndFlush(any());
    }

    @Test
    void tarjetaGuardadaUsaSnapshotAunqueCambieNominalYPlazoDelCatalogo() {
        MpsFabricacionItem existente = existente(2);
        semi.setLoteSize(new BigDecimal("100.0000")); semi.setTiempoDiasFabricacion(9);
        service.guardar(WEEK, solicitud(item(existente.getId(), 3)), actor);
        assertEquals(new BigDecimal("2.5000"), existente.getLoteSizeAplicado());
        assertEquals(1, existente.getTiempoDiasFabricacionAplicado());
        assertEquals(new BigDecimal("7.5000"), existente.getCantidadTotal());
        assertEquals(WEEK.minusDays(1).atStartOfDay(), existente.getLotes().getLast().getFechaInicio());
    }

    @Test
    void versionObsoletaRechazaAntesDeConsultarCatalogo() {
        GuardarProgramacionRequest request = solicitud(item(null, 1)); request.setVersion(6L);
        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.guardar(WEEK, request, actor));
        assertEquals(409, error.getStatusCode().value());
        verifyNoInteractions(semiRepo, itemRepo, detalleRepo, ordenService);
    }

    @Test
    void entregaDomingoYLotesCeroSonRechazados() {
        ItemRequest domingo = item(null, 1); domingo.setFechaEntrega(WEEK.plusDays(6));
        assertThrows(IllegalArgumentException.class, () -> service.guardar(WEEK, solicitud(domingo), actor));
        assertThrows(IllegalArgumentException.class, () -> service.guardar(WEEK, solicitud(item(null, 0)), actor));
        verifyNoInteractions(semiRepo, itemRepo, detalleRepo, ordenService);
    }

    @Test
    void reducirCancelaSoloUltimoOrdinalElegibleYUnAumentoNoReutilizaSuIdentidad() {
        programa.setEstado(EstadoMpsSemanal.CERRADO);
        MpsFabricacionItem existente = existente(3);
        vincularOf(existente, false, true, true);
        service.guardarCambios(WEEK, solicitud(item(existente.getId(), 2)), actor);
        assertEquals(EstadoMpsSemanalItem.CANCELADO, existente.getLotes().get(2).getEstado());
        assertEquals(EstadoMpsSemanalItem.ACTIVO, existente.getLotes().getFirst().getEstado());
        verify(ordenService).cancelarDesdeMps(203L, actor);
        service.guardarCambios(WEEK, solicitud(item(existente.getId(), 3)), actor);
        assertEquals(4, existente.getLotes().getLast().getLoteOrdinal());
        assertEquals(4, existente.getLotes().size());
        verify(ordenService).crearDesdeMps(argThat(lote -> lote.getLoteOrdinal() == 4
                && lote.getCantidad().compareTo(new BigDecimal("2.5")) == 0), eq(actor));
    }

    @Test
    void moverTarjetaConUnaOfProtegidaConservaFechasYNoReprograma() {
        programa.setEstado(EstadoMpsSemanal.APROBADO);
        MpsFabricacionItem existente = existente(2); vincularOf(existente, false, true);
        ItemRequest request = item(existente.getId(), 2); request.setFechaEntrega(WEEK.plusDays(1));
        assertThrows(ResponseStatusException.class, () -> service.guardarCambios(WEEK, solicitud(request), actor));
        assertEquals(WEEK, existente.getFechaEntrega());
        verify(ordenService, never()).reprogramarDesdeMps(any());
        verify(ordenService, never()).cancelarDesdeMps(anyLong(), any());
    }

    @Test
    void validarConjuntoCompletoImpideCancelarAntesDeDetectarAltaInvalida() {
        programa.setEstado(EstadoMpsSemanal.APROBADO);
        MpsFabricacionItem existente = existente(1); vincularOf(existente, true);
        ItemRequest nueva = item(null, 1); nueva.setLoteSizeEsperado(new BigDecimal("3"));
        assertThrows(ResponseStatusException.class, () -> service.guardarCambios(WEEK, solicitud(nueva), actor));
        assertEquals(EstadoMpsSemanalItem.ACTIVO, existente.getEstado());
        assertEquals(EstadoMpsSemanalItem.ACTIVO, existente.getLotes().getFirst().getEstado());
        verify(ordenService, never()).cancelarDesdeMps(anyLong(), any());
    }

    @Test
    void multiplicacionExactaRechazaDesbordamientoSinRedondear() {
        assertEquals(new BigDecimal("7.5000"), MpsFabricacionProgramacionService.cantidadTotal(new BigDecimal("2.5000"), 3));
        assertThrows(IllegalArgumentException.class,
                () -> MpsFabricacionProgramacionService.cantidadTotal(new BigDecimal("99999999999999.9999"), 2));
        assertThrows(IllegalArgumentException.class,
                () -> MpsFabricacionProgramacionService.cantidadTotal(new BigDecimal("2.5"), 1001));
        assertThrows(IllegalArgumentException.class,
                () -> MpsFabricacionProgramacionService.inicioPrevisto(WEEK, Integer.MAX_VALUE));
    }

    @Test
    void jsonNoTruncaLotesOPlazoFraccionariosYPreservaOmitidoNullYCero() throws Exception {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        assertThrows(JsonProcessingException.class, () -> mapper.readValue("{\"numeroLotes\":3.5}", ItemRequest.class));
        assertThrows(JsonProcessingException.class, () -> mapper.readValue("{\"tiempoDiasFabricacion\":1.5}", ProductoManufacturingDTO.class));
        ProductoManufacturingDTO omitido = mapper.readValue("{}", ProductoManufacturingDTO.class);
        ProductoManufacturingDTO nulo = mapper.readValue("{\"tiempoDiasFabricacion\":null}", ProductoManufacturingDTO.class);
        ProductoManufacturingDTO cero = mapper.readValue("{\"tiempoDiasFabricacion\":0}", ProductoManufacturingDTO.class);
        assertFalse(omitido.isTiempoDiasFabricacionPresent());
        assertTrue(nulo.isTiempoDiasFabricacionPresent()); assertNull(nulo.getTiempoDiasFabricacion());
        assertTrue(cero.isTiempoDiasFabricacionPresent()); assertEquals(0, cero.getTiempoDiasFabricacion());
    }

    private GuardarProgramacionRequest solicitud(ItemRequest... items) {
        GuardarProgramacionRequest request = new GuardarProgramacionRequest();
        request.setVersion(7L); request.setItems(List.of(items)); return request;
    }
    private ItemRequest item(Long id, int numeroLotes) {
        ItemRequest request = new ItemRequest(); request.setId(id); request.setSemiTerminadoId("S1");
        request.setFechaEntrega(WEEK); request.setNumeroLotes(numeroLotes);
        request.setLoteSizeEsperado(new BigDecimal("2.5000")); request.setTiempoDiasFabricacionEsperado(1);
        request.setUnidadMedidaEsperada("KG"); return request;
    }
    private MpsFabricacionItem existente(int numeroLotes) {
        MpsFabricacionItem item = new MpsFabricacionItem(); item.setId(11L); item.setMps(programa);
        item.setSemiTerminado(semi); item.setSemiTerminadoNombre(semi.getNombre()); item.setUnidadMedida("KG");
        item.setFechaEntrega(WEEK); item.setLoteSizeAplicado(new BigDecimal("2.5000"));
        item.setTiempoDiasFabricacionAplicado(1); item.setNumeroLotes(numeroLotes);
        item.setCantidadTotal(new BigDecimal("2.5000").multiply(BigDecimal.valueOf(numeroLotes)));
        programa.getItems().add(item);
        for (int ordinal = 1; ordinal <= numeroLotes; ordinal++) {
            MpsFabricacionDetalle detalle = new MpsFabricacionDetalle(); detalle.setId(100L + ordinal);
            detalle.setMps(programa); detalle.setItem(item); detalle.setLoteOrdinal(ordinal); detalle.setSemiTerminado(semi);
            detalle.setCantidad(new BigDecimal("2.5000")); detalle.setUnidadMedida("KG");
            detalle.setFechaInicio(WEEK.minusDays(1).atStartOfDay()); detalle.setFechaFinal(WEEK.atStartOfDay());
            item.getLotes().add(detalle); programa.getDetalles().add(detalle);
        }
        return item;
    }
    private void vincularOf(MpsFabricacionItem item, boolean... cancelables) {
        for (int index = 0; index < cancelables.length; index++) {
            OrdenFabricacion orden = new OrdenFabricacion(); orden.setOrdenFabricacionId(201L + index);
            item.getLotes().get(index).setOrdenFabricacion(orden);
            // Una OF cancelada deja de estar activa y ya no vuelve a cargarse en el segundo guardado.
            lenient().when(ordenRepo.findByIdForUpdate(orden.getOrdenFabricacionId())).thenReturn(Optional.of(orden));
            lenient().when(ordenService.esCancelable(orden)).thenReturn(cancelables[index]);
        }
    }
}
