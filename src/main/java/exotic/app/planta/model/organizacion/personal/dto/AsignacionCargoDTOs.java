package exotic.app.planta.model.organizacion.personal.dto;

import exotic.app.planta.model.organigrama.Cargo.PoliticaOcupacion;
import exotic.app.planta.model.organizacion.personal.AsignacionCargoEvento;
import exotic.app.planta.model.organizacion.personal.IntegrantePersonal;
import exotic.app.planta.model.commons.TipoIdentificacion;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public final class AsignacionCargoDTOs {
    private AsignacionCargoDTOs() { }

    public enum Operacion { ASIGNAR, REASIGNAR, RETIRAR }
    public enum FiltroAsignacion { TODOS, SIN_CARGO, CON_CARGO }
    public record CargoOpcion(String idCargo, String tituloCargo, String departamento,
                              PoliticaOcupacion politicaOcupacion, long ocupantes, String responsable) { }
    public record Catalogo(long revision, List<CargoOpcion> cargos) { }
    public record Trabajador(Long empleadoId, TipoIdentificacion tipoIdentificacion,
                             String numeroIdentificacion, String nombres, String apellidos, IntegrantePersonal.Estado estado,
                             IntegrantePersonal.Departamento departamento, String cargoActualId,
                             String cargoActualTitulo, String cargoAnteriorTexto, long version) {
        public static Trabajador fromEntity(IntegrantePersonal empleado) {
            var cargo = empleado.getCargoOrganigrama();
            return new Trabajador(empleado.getId(), empleado.getTipoIdentificacion(), empleado.getNumeroIdentificacion(),
                    empleado.getNombres(), empleado.getApellidos(), empleado.getEstado(),
                    empleado.getDepartamento(), cargo == null ? null : cargo.getIdCargo(),
                    cargo == null ? null : cargo.getTituloCargo(), empleado.getCargo(), empleado.getVersionAsignacionCargo());
        }
    }
    public record TrabajadorEsperado(Long empleadoId, Long version, String cargoActualId) { }
    public record LoteRequest(Operacion operacion, Long baseRevision, String cargoDestinoId, String motivo,
                              List<TrabajadorEsperado> trabajadores) { }
    public record LoteResultado(long revision, UUID loteId, List<Trabajador> actualizados) { }
    public record Evento(Long id, Long empleadoId, String nombreEmpleado, LocalDateTime fecha,
                         String cargoAnteriorId, String cargoAnteriorTitulo, String cargoDestinoId,
                         String cargoDestinoTitulo, String motivo, String usuarioResponsable, UUID loteId) {
        public static Evento fromEntity(AsignacionCargoEvento e) {
            return new Evento(e.getId(), e.getEmpleadoId(), e.getNombreEmpleado(), e.getFecha(),
                    e.getCargoAnteriorId(), e.getCargoAnteriorTitulo(), e.getCargoDestinoId(),
                    e.getCargoDestinoTitulo(), e.getMotivo(), e.getUsuarioResponsable(), e.getLoteId());
        }
    }
}
