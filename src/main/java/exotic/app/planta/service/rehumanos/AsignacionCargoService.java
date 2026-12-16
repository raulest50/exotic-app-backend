package exotic.app.planta.service.rehumanos;

import exotic.app.planta.config.AppTime;
import exotic.app.planta.model.organigrama.Cargo;
import exotic.app.planta.model.organigrama.OrganigramaEstado;
import exotic.app.planta.model.organizacion.personal.AsignacionCargoEvento;
import exotic.app.planta.model.organizacion.personal.IntegrantePersonal;
import exotic.app.planta.model.organizacion.personal.dto.AsignacionCargoDTOs.*;
import exotic.app.planta.model.users.ModuloSistema;
import exotic.app.planta.model.users.User;
import exotic.app.planta.model.users.UserAccessEvaluator;
import exotic.app.planta.repo.organigrama.CargoOrganigramaRepo;
import exotic.app.planta.repo.organigrama.OrganigramaEstadoRepo;
import exotic.app.planta.repo.personal.AsignacionCargoEventoRepo;
import exotic.app.planta.repo.personal.IntegrantePersonalRepo;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
public class AsignacionCargoService {
    private final IntegrantePersonalRepo empleados;
    private final CargoOrganigramaRepo cargos;
    private final OrganigramaEstadoRepo estados;
    private final AsignacionCargoEventoRepo eventos;

    @Transactional(readOnly = true)
    public Catalogo catalogo(User actor) {
        requireNivel(actor, 1);
        OrganigramaEstado estado = estados.findById(OrganigramaEstado.SINGLETON_ID)
                .orElseThrow(() -> new IllegalStateException("No existe el estado del organigrama."));
        Map<String, Long> ocupacion = new HashMap<>();
        empleados.contarOcupantesPorCargo().forEach(row -> ocupacion.put((String) row[0], ((Number) row[1]).longValue()));
        return new Catalogo(estado.getRevision(), cargos.findAllByOrderByIdCargoAsc().stream()
                .map(c -> new CargoOpcion(c.getIdCargo(), c.getTituloCargo(), c.getDepartamento(), c.getPoliticaOcupacion(),
                        ocupacion.getOrDefault(c.getIdCargo(), 0L), c.getUsuario() == null ? null : c.getUsuario().getUsername()))
                .toList());
    }

    @Transactional(readOnly = true)
    public Page<Trabajador> trabajadores(String q, IntegrantePersonal.Estado estado,
                                        IntegrantePersonal.Departamento departamento, String cargoId,
                                        FiltroAsignacion asignacion, Long empleadoId, int page, int size, User actor) {
        requireNivel(actor, 1);
        String busqueda = texto(q, 255, false);
        String cargoFiltro = texto(cargoId, 255, false);
        FiltroAsignacion filtro = asignacion == null ? FiltroAsignacion.TODOS : asignacion;
        Specification<IntegrantePersonal> spec = (root, query, cb) -> {
            List<Predicate> condiciones = new ArrayList<>();
            if (estado != null) condiciones.add(cb.equal(root.get("estado"), estado));
            if (departamento != null) condiciones.add(cb.equal(root.get("departamento"), departamento));
            if (empleadoId != null) condiciones.add(cb.equal(root.get("id"), empleadoId));
            if (cargoFiltro != null) condiciones.add(cb.equal(root.get("cargoOrganigrama").get("idCargo"), cargoFiltro));
            if (filtro == FiltroAsignacion.SIN_CARGO) condiciones.add(cb.isNull(root.get("cargoOrganigrama")));
            if (filtro == FiltroAsignacion.CON_CARGO) condiciones.add(cb.isNotNull(root.get("cargoOrganigrama")));
            if (busqueda != null) {
                String patron = "%" + busqueda.toLowerCase(Locale.ROOT).replace("\\", "\\\\")
                        .replace("%", "\\%").replace("_", "\\_") + "%";
                condiciones.add(cb.or(cb.like(cb.lower(root.get("nombres")), patron, '\\'),
                        cb.like(cb.lower(root.get("apellidos")), patron, '\\'),
                        cb.like(cb.lower(root.get("numeroIdentificacion")), patron, '\\')));
            }
            return cb.and(condiciones.toArray(Predicate[]::new));
        };
        return empleados.findAll(spec, pagina(page, size, Sort.by("apellidos", "nombres", "id")))
                .map(Trabajador::fromEntity);
    }

    /** El singleton serializa asignaciones, políticas y eliminaciones del grafo. */
    @Transactional
    public LoteResultado aplicarLote(LoteRequest request, User actor) {
        requireNivel(actor, 2);
        if (request == null || request.operacion() == null || request.baseRevision() == null || request.baseRevision() < 0)
            throw invalido("Indique la operación y la revisión del organigrama que revisó.");
        String motivo = texto(request.motivo(), 1500, true);
        if (request.trabajadores() == null || request.trabajadores().isEmpty())
            throw invalido("Seleccione al menos un trabajador.");
        Map<Long, TrabajadorEsperado> esperados = new TreeMap<>();
        for (TrabajadorEsperado esperado : request.trabajadores()) {
            if (esperado == null || esperado.empleadoId() == null || esperado.version() == null || esperado.version() < 0)
                throw invalido("Cada trabajador debe incluir su identificación y versión revisada.");
            if (esperados.putIfAbsent(esperado.empleadoId(), esperado) != null)
                throw invalido("La selección contiene trabajadores repetidos.");
        }
        String destinoId = texto(request.cargoDestinoId(), 255, false);
        if (request.operacion() == Operacion.RETIRAR && destinoId != null)
            throw invalido("El retiro no admite cargo de destino.");
        if (request.operacion() != Operacion.RETIRAR && destinoId == null)
            throw invalido("Seleccione un cargo de destino.");

        OrganigramaEstado estado = estados.findByIdForUpdate(OrganigramaEstado.SINGLETON_ID)
                .orElseThrow(() -> new IllegalStateException("No existe el estado del organigrama."));
        if (!Objects.equals(estado.getRevision(), request.baseRevision()))
            throw conflicto("El organigrama o su ocupación cambió. Recargue la selección y revísela antes de confirmar.");
        Cargo destino = destinoId == null ? null : cargos.findById(destinoId)
                .orElseThrow(() -> conflicto("El cargo de destino ya no existe. Recargue el catálogo."));

        List<IntegrantePersonal> cambios = new ArrayList<>();
        for (var entrada : esperados.entrySet()) {
            IntegrantePersonal empleado = empleados.findByIdForUpdate(entrada.getKey())
                    .orElseThrow(() -> conflicto("El trabajador " + entrada.getKey() + " ya no existe."));
            TrabajadorEsperado esperado = entrada.getValue();
            String actual = empleado.getCargoOrganigrama() == null ? null : empleado.getCargoOrganigrama().getIdCargo();
            if (empleado.getVersionAsignacionCargo() != esperado.version()
                    || !Objects.equals(actual, esperado.cargoActualId()))
                throw conflicto("La asignación del trabajador " + empleado.getId() + " cambió. Recargue y revise nuevamente.");
            if (destino != null && empleado.getEstado() != IntegrantePersonal.Estado.ACTIVO)
                throw conflicto("Solo se pueden asignar cargos a trabajadores activos: " + empleado.getId());
            if (request.operacion() == Operacion.ASIGNAR && actual != null && !Objects.equals(actual, destinoId))
                throw conflicto("El trabajador " + empleado.getId() + " ya tiene cargo. Utilice la reasignación explícita.");
            if (!Objects.equals(actual, destinoId)) cambios.add(empleado);
        }
        if (cambios.isEmpty()) throw invalido("La selección ya coincide con el destino; no hay cambios que guardar.");
        if (destino != null && destino.getPoliticaOcupacion() == Cargo.PoliticaOcupacion.UNA
                && empleados.countByCargoOrganigrama_IdCargo(destinoId) + cambios.size() > 1)
            throw conflicto("El cargo de destino admite un solo ocupante y el lote excede su capacidad.");

        UUID loteId = UUID.randomUUID();
        var fecha = AppTime.now();
        List<AsignacionCargoEvento> historia = new ArrayList<>();
        for (IntegrantePersonal empleado : cambios) {
            Cargo anterior = empleado.getCargoOrganigrama();
            AsignacionCargoEvento evento = new AsignacionCargoEvento();
            evento.setEmpleadoId(empleado.getId());
            evento.setNombreEmpleado((empleado.getNombres() + " " + empleado.getApellidos()).trim());
            evento.setFecha(fecha);
            evento.setCargoAnteriorId(anterior == null ? null : anterior.getIdCargo());
            evento.setCargoAnteriorTitulo(empleado.getCargoVigente());
            evento.setCargoDestinoId(destinoId);
            evento.setCargoDestinoTitulo(destino == null ? null : destino.getTituloCargo());
            evento.setMotivo(motivo);
            evento.setUsuarioResponsable(actor.getUsername());
            evento.setActorId(actor.getId());
            evento.setLoteId(loteId);
            historia.add(evento);
            empleado.setCargoOrganigrama(destino);
            // El texto anterior queda en la evidencia, nunca como cargo vigente después de un retiro.
            empleado.setCargo(null);
            empleado.setVersionAsignacionCargo(Math.addExact(empleado.getVersionAsignacionCargo(), 1));
        }
        empleados.saveAllAndFlush(cambios);
        eventos.saveAllAndFlush(historia);
        estado.setRevision(Math.addExact(estado.getRevision(), 1));
        estado.setActualizadoEn(fecha);
        estado.setActualizadoPor(actor.getUsername().substring(0, Math.min(120, actor.getUsername().length())));
        estados.saveAndFlush(estado);
        return new LoteResultado(estado.getRevision(), loteId, cambios.stream().map(Trabajador::fromEntity).toList());
    }

    @Transactional(readOnly = true)
    public Page<Evento> historial(Long empleadoId, int page, int size, User actor) {
        requireNivel(actor, 1);
        if (empleadoId == null) throw invalido("Indique el trabajador cuyo historial desea consultar.");
        if (!empleados.existsById(empleadoId)) throw new ResponseStatusException(NOT_FOUND, "Trabajador no encontrado.");
        return eventos.findByEmpleadoIdOrderByIdDesc(empleadoId, pagina(page, size, Sort.unsorted())).map(Evento::fromEntity);
    }

    private static Pageable pagina(int page, int size, Sort sort) {
        return PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)), sort);
    }

    private static void requireNivel(User actor, int requerido) {
        if (actor == null || actor.getId() == null) throw new ResponseStatusException(UNAUTHORIZED, "No autenticado.");
        boolean master = "master".equalsIgnoreCase(actor.getUsername());
        if (actor.getEstado() != 1 && !master) throw new ResponseStatusException(FORBIDDEN, "La cuenta no está activa.");
        if (master || "super_master".equalsIgnoreCase(actor.getUsername())) return;
        if (UserAccessEvaluator.tabNivel(actor, ModuloSistema.PERSONAL_PLANTA, "ASIGNACION_CARGOS").orElse(0) < requerido)
            throw new ResponseStatusException(FORBIDDEN, "No tiene el nivel requerido en Gestión Humana / Asignación de cargos.");
    }

    private static String texto(String value, int max, boolean requerido) {
        String normalized = value == null ? null : value.trim();
        if (normalized != null && normalized.isEmpty()) normalized = null;
        if (requerido && normalized == null) throw invalido("Indique el motivo de la operación.");
        if (normalized != null && normalized.length() > max) throw invalido("El texto supera la longitud permitida.");
        return normalized;
    }

    private static ResponseStatusException invalido(String message) { return new ResponseStatusException(BAD_REQUEST, message); }
    private static ResponseStatusException conflicto(String message) { return new ResponseStatusException(CONFLICT, message); }
}
