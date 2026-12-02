package exotic.app.planta.service.productos;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import exotic.app.planta.model.producto.Material;
import exotic.app.planta.model.producto.Producto;
import exotic.app.planta.model.producto.SemiTerminado;
import exotic.app.planta.model.producto.dto.manufacturing.ProductoManufacturingDTO;
import exotic.app.planta.repo.producto.*;
import exotic.app.planta.repo.producto.manufacturing.snapshots.ManufacturingVersionRepo;
import exotic.app.planta.repo.producto.procesos.AreaProduccionRepo;
import exotic.app.planta.repo.producto.procesos.ProcesoProduccionRepo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Verifica el efecto de una actualización pública, además de la presencia del campo JSON. */
@ExtendWith(MockitoExtension.class)
class ProductoManufacturingPlazoOfTest {
    @Mock ProductoRepo productoRepo;
    @Mock TerminadoRepo terminadoRepo;
    @Mock SemiTerminadoRepo semiRepo;
    @Mock MaterialRepo materialRepo;
    @Mock CategoriaRepo categoriaRepo;
    @Mock ProcesoProduccionRepo procesoRepo;
    @Mock AreaProduccionRepo areaRepo;
    @Mock ManufacturingVersionRepo versionRepo;
    @Mock ProductoCostoService costos;
    @Mock UnidadMedidaProductoService unidades;

    private final ObjectMapper mapper = new ObjectMapper();
    private ProductoManufacturingService service;
    private SemiTerminado destino;

    @BeforeEach
    void preparar() {
        service = new ProductoManufacturingService(productoRepo, terminadoRepo, semiRepo,
                materialRepo, categoriaRepo, procesoRepo, areaRepo, versionRepo, mapper, costos, unidades);
        destino = new SemiTerminado();
        destino.setProductoId("S1");
        destino.setNombre("Base existente");
        destino.setTipoUnidades("KG");
        destino.setInventareable(true);
        destino.setRequiereOrdenFabricacion(true);
        destino.setPrefijoLote("BASE");
        destino.setLoteSize(new BigDecimal("2.5000"));
        destino.setTiempoDiasFabricacion(4);
        destino.setInsumos(new ArrayList<>());
        when(productoRepo.findById("S1")).thenReturn(Optional.of(destino));
    }

    static Stream<Arguments> actualizaciones() {
        return Stream.of(
                Arguments.of("omitido conserva configuración", false, null, 4),
                Arguments.of("null elimina configuración", true, null, null),
                Arguments.of("cero permite entrega el mismo día", true, 0, 0),
                Arguments.of("entero positivo reemplaza plazo", true, 2, 2));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("actualizaciones")
    void actualizarConservaODistinguePlazoSegunPresencia(
            String caso, boolean presente, Integer solicitado, Integer esperado) throws Exception {
        Material materia = new Material();
        materia.setProductoId("M1");
        materia.setNombre("Materia de prueba");
        materia.setTipoUnidades("KG");
        when(productoRepo.findById("M1")).thenReturn(Optional.of(materia));
        when(productoRepo.save(any(Producto.class))).thenAnswer(call -> call.getArgument(0));
        when(costos.actualizarCosto(eq("S1"), any(BigDecimal.class), any()))
                .thenAnswer(call -> new ProductoCostoService.ResultadoCambio(
                        destino, BigDecimal.ZERO, BigDecimal.ZERO, false, 0));

        ProductoManufacturingDTO result = service.updateProductoManufacturing("S1", solicitud(presente, solicitado));

        assertEquals(esperado, destino.getTiempoDiasFabricacion(), caso);
        assertEquals(esperado, result.getTiempoDiasFabricacion(), "La respuesta confirma el valor aplicado");
        assertEquals(new BigDecimal("2.5000"), destino.getLoteSize(), "Omitir nominal conserva su valor exacto");
        assertEquals(new BigDecimal("2.5000"), result.getLoteSize());
        assertEquals("KG", result.getTipoUnidades());
        assertTrue(destino.isRequiereOrdenFabricacion());
        verify(productoRepo).save(destino);
        verify(versionRepo).save(any());
    }

    @Test
    void plazoNegativoSeRechazaSinGuardarNiSustituirElAnterior() throws Exception {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.updateProductoManufacturing("S1", solicitud(true, -1)));

        assertTrue(error.getMessage().contains("entero no negativo"));
        assertEquals(4, destino.getTiempoDiasFabricacion());
        verify(productoRepo, never()).save(any());
        verifyNoInteractions(costos, versionRepo);
    }

    private ProductoManufacturingDTO solicitud(boolean presente, Integer plazo) throws Exception {
        // Cliente anterior: receta histórica válida y sin los parámetros nuevos.
        ObjectNode json = (ObjectNode) mapper.readTree("""
                {"productoId":"S1","tipoProducto":"S","nombre":"Base actualizada",
                 "tipoUnidades":"KG","inventareable":true,"prefijoLote":"BASE",
                 "insumos":[{"productoId":"M1","cantidadRequerida":1.0}],
                 "procesoProduccionCompleto":{"rendimientoTeorico":100,
                   "nodes":[
                     {"nodeType":"INSUMO","frontendId":"in","inputProductoId":"M1","posicionX":0,"posicionY":0},
                     {"nodeType":"TARGET","frontendId":"out","posicionX":300,"posicionY":0}],
                   "edges":[{"frontendId":"in-out","sourceFrontendId":"in","targetFrontendId":"out"}]}}
                """);
        if (presente) {
            if (plazo == null) json.putNull("tiempoDiasFabricacion");
            else json.put("tiempoDiasFabricacion", plazo);
        }
        return mapper.treeToValue(json, ProductoManufacturingDTO.class);
    }
}
