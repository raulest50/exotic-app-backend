package exotic.app.planta.service.produccion;

import exotic.app.planta.model.organizacion.AreaOperativa;
import exotic.app.planta.model.producto.SemiTerminado;
import exotic.app.planta.model.produccion.*;
import exotic.app.planta.model.produccion.dto.MpsFabricacionDTOs.ProgramaResponse;
import exotic.app.planta.model.produccion.dto.MpsFabricacionProgramacionDTOs.*;
import exotic.app.planta.model.produccion.fabricacion.*;
import exotic.app.planta.model.users.User;
import exotic.app.planta.repo.producto.SemiTerminadoRepo;
import exotic.app.planta.repo.produccion.fabricacion.*;
import exotic.app.planta.service.master.configs.MasterDirectiveService;
import jakarta.persistence.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjusters;
import java.util.*;

/** Programación OF propia: entrega -> tarjeta congelada -> tandas individuales. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly=true)
public class MpsFabricacionProgramacionService {
    private final MpsFabricacionSemanalRepo programaRepo;
    private final MpsFabricacionItemRepo itemRepo;
    private final MpsFabricacionDetalleRepo detalleRepo;
    private final SemiTerminadoRepo semiRepo;
    private final OrdenFabricacionRepo ordenRepo;
    private final OrdenFabricacionService ordenService;
    private final MpsFabricacionService programaService;
    private final MasterDirectiveService masterDirectiveService;
    private final Clock applicationClock;
    @PersistenceContext private EntityManager entityManager;

    @Transactional(rollbackFor=Exception.class)
    public ProgramaResponse guardar(LocalDate week, GuardarProgramacionRequest request, User actor) {
        return guardarInterno(week,request,actor,false);
    }
    @Transactional(rollbackFor=Exception.class)
    public ProgramaResponse guardarCambios(LocalDate week, GuardarProgramacionRequest request, User actor) {
        return guardarInterno(week,request,actor,true);
    }

    private ProgramaResponse guardarInterno(LocalDate week, GuardarProgramacionRequest request, User actor, boolean aprobado) {
        MpsFabricacionService.validarSemana(week);
        if (request==null || request.getItems()==null || request.getItems().size()>1000 || actor==null)
            throw new IllegalArgumentException("La programación, su usuario y sus tarjetas son obligatorios.");
        MpsFabricacionSemanal programa=programaRepo.findByWeekForUpdate(week).orElse(null);
        if (programa!=null) entityManager.refresh(programa,LockModeType.PESSIMISTIC_WRITE);
        if (programa==null ? request.getVersion()!=null : !Objects.equals(request.getVersion(),programa.getVersion()))
            throw conflicto("El MPS OF cambió. Recargue antes de guardar.");
        if (programa!=null && programa.getModeloProgramacion()!=ModeloMpsFabricacion.LOTES_ENTREGA)
            throw conflicto("Este programa conserva tandas históricas y debe utilizar su flujo original.");
        if (aprobado && (programa==null || programa.getEstado()==EstadoMpsSemanal.BORRADOR)
                || !aprobado && programa!=null && programa.getEstado()!=EstadoMpsSemanal.BORRADOR)
            throw conflicto("La operación no corresponde al estado actual del programa.");
        boolean existente=programa!=null;
        if (programa==null) {
            programa=new MpsFabricacionSemanal(); programa.setWeekStartDate(week);
            programa.setCreadoEn(LocalDateTime.now(applicationClock)); programa.setCreadoPor(actor.getUsername());
            programa.setActualizadoEn(programa.getCreadoEn()); programa.setActualizadoPor(actor.getUsername());
        }
        Map<Long,MpsFabricacionItem> previos=new HashMap<>();
        programa.getItems().forEach(i->previos.put(i.getId(),i));
        Set<Long> usados=new HashSet<>(); Set<String> claves=new HashSet<>(); long total=0;
        Map<String,SemiTerminado> productos=new HashMap<>();
        for (ItemRequest item:request.getItems()) {
            validarItem(week,item);
            total+=item.getNumeroLotes();
            if (total>1000) throw new IllegalArgumentException("El programa admite hasta 1000 lotes activos.");
            if (!claves.add(item.getSemiTerminadoId().trim()+"|"+item.getFechaEntrega()))
                throw new IllegalArgumentException("Solo puede existir una tarjeta del semiterminado por día de entrega.");
            if (item.getId()!=null && (!usados.add(item.getId()) || !previos.containsKey(item.getId())
                    || previos.get(item.getId()).getEstado()!=EstadoMpsSemanalItem.ACTIVO))
                throw new IllegalArgumentException("La tarjeta está repetida, cancelada o no pertenece a este programa.");
        }
        // Orden estable de catálogo antes de bloquear órdenes; coordina emisión y cambios concurrentes de parámetros.
        for (String id:request.getItems().stream().map(i->i.getSemiTerminadoId().trim()).distinct().sorted().toList()) {
            SemiTerminado semi=semiRepo.findByIdForMpsUpdate(id).orElseThrow(()->new IllegalArgumentException("Semiterminado no encontrado: "+id));
            entityManager.refresh(semi,LockModeType.PESSIMISTIC_WRITE); productos.put(id,semi);
        }
        for (MpsFabricacionDetalle detalle:programa.getDetalles().stream()
                .filter(d->d.getEstado()==EstadoMpsSemanalItem.ACTIVO && d.getOrdenFabricacion()!=null)
                .sorted(Comparator.comparing(d->d.getOrdenFabricacion().getOrdenFabricacionId())).toList()) {
            OrdenFabricacion orden=ordenRepo.findByIdForUpdate(detalle.getOrdenFabricacion().getOrdenFabricacionId()).orElseThrow();
            entityManager.refresh(orden,LockModeType.PESSIMISTIC_WRITE); detalle.setOrdenFabricacion(orden);
        }
        // Se valida el conjunto completo antes de cancelar, reprogramar o crear tandas.
        for (MpsFabricacionItem anterior:programa.getItems()) {
            if (anterior.getEstado()==EstadoMpsSemanalItem.ACTIVO && !usados.contains(anterior.getId())) {
                validarVentana(anterior.getFechaEntrega(),aprobado);
                if (activos(anterior).stream().anyMatch(d->!cancelable(d))) throw conflicto("La tarjeta contiene OF con ejecución o dispensaciones reales.");
            }
        }
        for (ItemRequest item:request.getItems()) {
            MpsFabricacionItem anterior=item.getId()==null?null:previos.get(item.getId());
            if (anterior==null) {
                validarVentana(item.getFechaEntrega(),aprobado);
                validarCatalogo(productos.get(item.getSemiTerminadoId().trim()),item);
                if (aprobado && !masterDirectiveService.isMpsFabricacionPermitirAgregarSemiterminadosAprobado()
                        && programa.getItems().stream().noneMatch(i->i.getSemiTerminado().getProductoId().equals(item.getSemiTerminadoId().trim())))
                    throw conflicto("Agregar semiterminados nuevos en MPS OF aprobada está deshabilitado por directiva.");
                cantidadTotal(productos.get(item.getSemiTerminadoId().trim()).getLoteSize(),item.getNumeroLotes());
                inicioPrevisto(item.getFechaEntrega(),productos.get(item.getSemiTerminadoId().trim()).getTiempoDiasFabricacion());
            } else {
                if (!anterior.getSemiTerminado().getProductoId().equals(item.getSemiTerminadoId().trim()))
                    throw new IllegalArgumentException("Para cambiar el producto, retire la tarjeta y agregue otra.");
                boolean movido=!anterior.getFechaEntrega().equals(item.getFechaEntrega());
                boolean texto=!Objects.equals(normalizar(anterior.getObservaciones()),normalizar(item.getObservaciones()));
                boolean cantidad=anterior.getNumeroLotes()!=item.getNumeroLotes();
                if (movido || texto || cantidad) {
                    validarVentana(anterior.getFechaEntrega(),aprobado); validarVentana(item.getFechaEntrega(),aprobado);
                    if ((movido || texto) && activos(anterior).stream().anyMatch(d->!cancelable(d)))
                        throw conflicto("No se puede mover o reescribir una tarjeta con ejecución o dispensaciones reales.");
                    long protegidos=activos(anterior).stream().filter(d->!cancelable(d)).count();
                    if (item.getNumeroLotes()<protegidos) throw conflicto("El número de lotes no puede ser menor que sus OF protegidas.");
                    cantidadTotal(anterior.getLoteSizeAplicado(),item.getNumeroLotes());
                    inicioPrevisto(item.getFechaEntrega(),anterior.getTiempoDiasFabricacionAplicado());
                }
            }
        }
        if (!existente) programaRepo.saveAndFlush(programa);
        for (MpsFabricacionItem anterior:programa.getItems()) {
            if (anterior.getEstado()==EstadoMpsSemanalItem.ACTIVO && !usados.contains(anterior.getId())) {
                for (MpsFabricacionDetalle d:activos(anterior)) cancelar(d,actor);
                anterior.setEstado(EstadoMpsSemanalItem.CANCELADO); anterior.setNumeroLotes(0); anterior.setCantidadTotal(BigDecimal.ZERO);
            }
        }
        // Conserva las cancelaciones antes de insertar sustitutas. La unicidad activa diferida
        // admite además intercambios de fecha entre tarjetas del mismo producto en este lote atómico.
        programaRepo.flush();
        int posicion=0;
        for (ItemRequest requestItem:request.getItems()) {
            MpsFabricacionItem item=requestItem.getId()==null?null:previos.get(requestItem.getId());
            if (item==null) {
                SemiTerminado semi=productos.get(requestItem.getSemiTerminadoId().trim());
                item=new MpsFabricacionItem(); item.setMps(programa); item.setSemiTerminado(semi);
                item.setSemiTerminadoNombre(semi.getNombre()); item.setUnidadMedida(semi.getTipoUnidades().trim());
                item.setLoteSizeAplicado(semi.getLoteSize()); item.setTiempoDiasFabricacionAplicado(semi.getTiempoDiasFabricacion());
                item.setFechaEntrega(requestItem.getFechaEntrega()); item.setNumeroLotes(requestItem.getNumeroLotes());
                item.setCantidadTotal(cantidadTotal(item.getLoteSizeAplicado(),item.getNumeroLotes()));
                item.setPosicion(posicion); item.setObservaciones(normalizar(requestItem.getObservaciones()));
                programa.getItems().add(item); itemRepo.saveAndFlush(item);
            }
            List<MpsFabricacionDetalle> actuales=activos(item);
            int faltantes=requestItem.getNumeroLotes()-actuales.size();
            if (faltantes<0) {
                int retirar=-faltantes;
                for (MpsFabricacionDetalle d:actuales.stream().sorted(Comparator.comparing(MpsFabricacionDetalle::getLoteOrdinal).reversed()).toList()) {
                    if (retirar==0) break;
                    if (cancelable(d)) { cancelar(d,actor); retirar--; }
                }
                if (retirar!=0) throw conflicto("No existen suficientes lotes cancelables.");
            }
            LocalDateTime inicio=inicioPrevisto(requestItem.getFechaEntrega(),item.getTiempoDiasFabricacionAplicado());
            LocalDateTime finalPrevisto=requestItem.getFechaEntrega().atStartOfDay();
            boolean reprogramar=!item.getFechaEntrega().equals(requestItem.getFechaEntrega())
                    || !Objects.equals(item.getObservaciones(),normalizar(requestItem.getObservaciones()));
            if (reprogramar) for (MpsFabricacionDetalle d:activos(item)) {
                d.setFechaInicio(inicio); d.setFechaFinal(finalPrevisto); d.setObservaciones(normalizar(requestItem.getObservaciones()));
                if (d.getOrdenFabricacion()!=null) {
                    OrdenFabricacion orden=d.getOrdenFabricacion(); orden.setFechaLanzamiento(inicio);
                    orden.setFechaFinalPlanificada(finalPrevisto); orden.setObservaciones(d.getObservaciones());
                    ordenService.reprogramarDesdeMps(orden);
                }
            }
            item.setFechaEntrega(requestItem.getFechaEntrega()); item.setObservaciones(normalizar(requestItem.getObservaciones()));
            item.setNumeroLotes(requestItem.getNumeroLotes()); item.setCantidadTotal(cantidadTotal(item.getLoteSizeAplicado(),item.getNumeroLotes()));
            item.setPosicion(posicion++);
            int ordinal=item.getLotes().stream().map(MpsFabricacionDetalle::getLoteOrdinal).filter(Objects::nonNull).mapToInt(Integer::intValue).max().orElse(0);
            for (int n=0;n<Math.max(faltantes,0);n++) {
                MpsFabricacionDetalle d=new MpsFabricacionDetalle(); d.setMps(programa); d.setItem(item); d.setLoteOrdinal(++ordinal);
                d.setSemiTerminado(item.getSemiTerminado()); d.setUnidadMedida(item.getUnidadMedida()); d.setCantidad(item.getLoteSizeAplicado());
                d.setFechaInicio(inicio); d.setFechaFinal(finalPrevisto); d.setObservaciones(item.getObservaciones());
                d.setPosicion(programa.getDetalles().size()); programa.getDetalles().add(d); item.getLotes().add(d);
                detalleRepo.saveAndFlush(d);
                // Solo se emiten las tandas ACTIVO recién creadas. crearDesdeMps vuelve a comprobar
                // estado aprobado/cerrado, identidad, elegibilidad, unidad y habilitación del flujo.
                if (programa.getEstado()==EstadoMpsSemanal.CERRADO) ordenService.crearDesdeMps(d,actor);
            }
        }
        programaService.actualizar(programa,actor,existente);
        return programaService.toResponse(week,programa,null);
    }

    private void validarItem(LocalDate week,ItemRequest item) {
        if (item==null || item.getSemiTerminadoId()==null || item.getSemiTerminadoId().isBlank()
                || item.getNumeroLotes()==null || item.getNumeroLotes()<1 || item.getNumeroLotes()>1000
                || item.getFechaEntrega()==null || item.getFechaEntrega().isBefore(week) || item.getFechaEntrega().isAfter(week.plusDays(5))
                || item.getFechaEntrega().getYear()<1 || item.getFechaEntrega().getYear()>9999
                || item.getObservaciones()!=null && item.getObservaciones().length()>2000)
            throw new IllegalArgumentException("Revise semiterminado, lotes enteros positivos y entrega de lunes a sábado.");
    }
    private void validarCatalogo(SemiTerminado semi,ItemRequest request) {
        String motivo=motivoCatalogo(semi);
        if (motivo!=null) throw new IllegalArgumentException(motivo);
        if (request.getLoteSizeEsperado()==null || semi.getLoteSize().compareTo(request.getLoteSizeEsperado())!=0
                || !Objects.equals(semi.getTiempoDiasFabricacion(),request.getTiempoDiasFabricacionEsperado())
                || !Objects.equals(semi.getTipoUnidades().trim(),request.getUnidadMedidaEsperada()))
            throw conflicto("Cambió el tamaño, plazo o unidad del semiterminado. Actualice su selección.");
    }
    private static String motivoCatalogo(SemiTerminado semi) {
        if (!semi.isRequiereOrdenFabricacion()) return "El semiterminado no está habilitado para OF.";
        if (semi.getLoteSize()==null || semi.getLoteSize().signum()<=0 || semi.getLoteSize().scale()>4
                || semi.getLoteSize().precision()-semi.getLoteSize().scale()>14) return "Configure un tamaño nominal OF positivo, de hasta cuatro decimales.";
        if (semi.getTiempoDiasFabricacion()==null || semi.getTiempoDiasFabricacion()<0) return "Configure el plazo de fabricación OF en días calendario.";
        if (semi.getTipoUnidades()==null || semi.getTipoUnidades().isBlank()) return "Configure la unidad del semiterminado.";
        if (semi.getPrefijoLote()==null || semi.getPrefijoLote().isBlank()) return "Configure el prefijo del lote del semiterminado.";
        return null;
    }
    public static BigDecimal cantidadTotal(BigDecimal nominal,int lotes) {
        if (nominal==null || nominal.signum()<=0 || lotes<1 || lotes>1000) throw new IllegalArgumentException("El nominal y los lotes deben ser positivos.");
        BigDecimal total=nominal.multiply(BigDecimal.valueOf(lotes));
        if (total.scale()>4 || total.precision()-total.scale()>14) throw new IllegalArgumentException("La cantidad excede 14 enteros y 4 decimales.");
        return total;
    }
    public static LocalDateTime inicioPrevisto(LocalDate entrega,int plazo) {
        try {
            LocalDate inicio=entrega.minusDays(plazo);
            if (plazo<0 || inicio.getYear()<1 || inicio.getYear()>9999)
                throw new IllegalArgumentException("El plazo OF produce un inicio fuera del rango de fechas admitido (años 1 a 9999).");
            return inicio.atStartOfDay();
        } catch (DateTimeException | ArithmeticException e) {
            throw new IllegalArgumentException("El plazo OF no es compatible con la fecha de entrega.",e);
        }
    }
    private void validarVentana(LocalDate fecha,boolean aprobado) {
        if (!aprobado && fecha.isBefore(LocalDate.now(applicationClock).plusDays(masterDirectiveService.getMpsFabricacionDiasBloqueoEdicion())))
            throw conflicto("La entrega está fuera de la ventana de edición del MPS OF.");
    }
    private List<MpsFabricacionDetalle> activos(MpsFabricacionItem item) {
        return item.getLotes().stream().filter(d->d.getEstado()==EstadoMpsSemanalItem.ACTIVO).toList();
    }
    private boolean cancelable(MpsFabricacionDetalle d) { return d.getOrdenFabricacion()==null || ordenService.esCancelable(d.getOrdenFabricacion()); }
    private void cancelar(MpsFabricacionDetalle d,User actor) {
        if (!cancelable(d)) throw conflicto("La OF tiene ejecución o dispensaciones reales.");
        if (d.getOrdenFabricacion()!=null) ordenService.cancelarDesdeMps(d.getOrdenFabricacion().getOrdenFabricacionId(),actor);
        d.setEstado(EstadoMpsSemanalItem.CANCELADO);
    }
    private static String normalizar(String text) { return text==null || text.isBlank()?null:text.trim(); }
    private static ResponseStatusException conflicto(String text) { return new ResponseStatusException(HttpStatus.CONFLICT,text); }

    public Page<SemiterminadoOption> semiterminados(String search,String tipo,int page,int size) {
        if (page<0 || size<1 || size>50 || !("ID".equals(tipo)||"NOMBRE".equals(tipo))) throw new IllegalArgumentException("Búsqueda o paginación no válida.");
        return semiRepo.buscarPickerMps(search==null?"":search.trim(),tipo,PageRequest.of(page,size)).map(semi->{
            SemiterminadoOption dto=new SemiterminadoOption(); dto.setProductoId(semi.getProductoId()); dto.setNombre(semi.getNombre());
            dto.setUnidadMedida(semi.getTipoUnidades()); dto.setLoteSize(semi.getLoteSize()); dto.setTiempoDiasFabricacion(semi.getTiempoDiasFabricacion());
            dto.setPrefijoLote(semi.getPrefijoLote()); dto.setMotivoBloqueo(motivoCatalogo(semi)); dto.setSeleccionable(dto.getMotivoBloqueo()==null); return dto;
        });
    }

    public List<SemanaResponse> semanas(int anioSemana,AreaOperativa area) {
        if (anioSemana<1900 || anioSemana>9998) throw new IllegalArgumentException("Año ISO no válido.");
        LocalDate primero=LocalDate.of(anioSemana,1,4).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate limite=LocalDate.of(anioSemana+1,1,4).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        Map<LocalDate,MpsFabricacionSemanal> existentes=new HashMap<>();
        programaRepo.findByWeekStartDateBetweenOrderByWeekStartDate(primero,limite.minusDays(1)).forEach(m->existentes.put(m.getWeekStartDate(),m));
        List<SemanaResponse> result=new ArrayList<>();
        for (LocalDate fecha=primero;fecha.isBefore(limite);fecha=fecha.plusWeeks(1)) {
            MpsFabricacionSemanal programa=existentes.get(fecha);
            SemanaResponse dto=new SemanaResponse(); dto.setAnioSemana(anioSemana); dto.setNumeroSemana(fecha.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
            dto.setCodigo("S"+String.format(Locale.ROOT,"%02d",dto.getNumeroSemana())+"-"+anioSemana); dto.setStartDate(fecha);
            if (programa!=null) {
                dto.setMpsId(programa.getId()); dto.setEstado(programa.getEstado()); dto.setModeloProgramacion(programa.getModeloProgramacion());
                dto.setFechaGeneracionOfs(programa.getFechaEmision());
                // La consulta central del carrusel solo necesita cabeceras, no materializar todos sus lotes.
                if (area!=null && area.getAlcanceMps()==exotic.app.planta.model.organizacion.AlcanceMps.SOLO_RUTA) {
                    ProgramaResponse visible=programaService.toResponse(fecha,programa,area);
                    if (visible.getItems().isEmpty() && visible.getPropuestas().isEmpty()) {
                        dto.setMpsId(null); dto.setEstado(null); dto.setFechaGeneracionOfs(null);
                        dto.setModeloProgramacion(ModeloMpsFabricacion.LOTES_ENTREGA);
                    }
                }
            }
            dto.setEndDate(fecha.plusDays(dto.getModeloProgramacion()==ModeloMpsFabricacion.LEGADO_INICIO?6:5)); result.add(dto);
        }
        return result;
    }
}
