package exotic.app.planta.model.users.dto;

import exotic.app.planta.model.commons.TipoIdentificacion;
import exotic.app.planta.dto.IdentificacionCambioDTOs.Propagacion;
import lombok.Data;

import java.time.LocalDate;

@Data
public class UpdateUserInfoDTO {

    private TipoIdentificacion tipoIdentificacion;
    private String numeroIdentificacion;
    private Propagacion confirmacionIdentificacion;
    private String username;
    private String nombreCompleto;
    private String email;
    private String cel;
    private String direccion;
    private LocalDate fechaNacimiento;
}
