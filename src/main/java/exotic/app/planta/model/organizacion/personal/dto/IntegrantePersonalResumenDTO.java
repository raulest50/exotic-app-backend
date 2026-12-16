package exotic.app.planta.model.organizacion.personal.dto;

import exotic.app.planta.model.organizacion.personal.IntegrantePersonal;
import exotic.app.planta.model.commons.TipoIdentificacion;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDate;

@Data
@Builder
public class IntegrantePersonalResumenDTO {
    private Long id;
    private TipoIdentificacion tipoIdentificacion;
    private String numeroIdentificacion;
    private String nombres;
    private String apellidos;
    private String cargo;
    private String cargoOrganigramaId;
    private IntegrantePersonal.Departamento departamento;
    private String centroDeCosto;
    private String centroDeProduccion;
    private Integer salario;
    private IntegrantePersonal.Estado estado;
    private LocalDate fechaIngreso;

    public static IntegrantePersonalResumenDTO fromEntity(IntegrantePersonal integrante) {
        if (integrante == null) {
            return null;
        }
        return IntegrantePersonalResumenDTO.builder()
                .id(integrante.getId())
                .tipoIdentificacion(integrante.getTipoIdentificacion())
                .numeroIdentificacion(integrante.getNumeroIdentificacion())
                .nombres(integrante.getNombres())
                .apellidos(integrante.getApellidos())
                .cargo(integrante.getCargoVigente())
                .cargoOrganigramaId(integrante.getCargoOrganigrama() == null ? null : integrante.getCargoOrganigrama().getIdCargo())
                .departamento(integrante.getDepartamento())
                .centroDeCosto(integrante.getCentroDeCosto())
                .centroDeProduccion(integrante.getCentroDeProduccion())
                .salario(integrante.getSalario())
                .estado(integrante.getEstado())
                .fechaIngreso(integrante.getFechaIngreso())
                .build();
    }
}
