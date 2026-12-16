package exotic.app.planta.dto;

import exotic.app.planta.model.commons.TipoIdentificacion;

/** Explicit snapshots reviewed before updating linked identities in one transaction. */
public final class IdentificacionCambioDTOs {
    private IdentificacionCambioDTOs() { }

    public record Documento(TipoIdentificacion tipoIdentificacion, String numeroIdentificacion) { }
    public record Propagacion(Long usuarioId, Long integranteId, String usuarioNombre, String integranteNombre,
                              Documento documentoUsuario, Documento documentoIntegrante, Documento documentoNuevo) { }
    public record Error(String code, String detail, Propagacion propagacion) { }
}
