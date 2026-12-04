package exotic.app.planta.resource.rehumanos;

import exotic.app.planta.dto.ErrorResponse;
import exotic.app.planta.model.organizacion.personal.dto.VisitanteDTOs.Configuracion;
import exotic.app.planta.model.organizacion.personal.dto.VisitanteDTOs.GuardarConfiguracionRequest;
import exotic.app.planta.model.users.ModuloSistema;
import exotic.app.planta.model.users.User;
import exotic.app.planta.security.ModuleTabAccessGuard;
import exotic.app.planta.service.rehumanos.VisitantesPrivacidadService;
import jakarta.persistence.OptimisticLockException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Administracion autenticada; no forma parte del autorregistro publico. */
@RestController
@RequestMapping("/api/visitantes/configuracion")
@RequiredArgsConstructor
public class VisitantesConfiguracionResource {
    private static final String TAB = "REGISTRO_VISITANTES";
    private final VisitantesPrivacidadService service;
    private final ModuleTabAccessGuard guard;

    @GetMapping
    public ResponseEntity<Configuracion> obtener(Authentication authentication) {
        guard.requireTabAccess(authentication, ModuloSistema.ADMINISTRACION_GLOBAL, TAB, 1,
                "No tiene acceso a la configuracion del registro de visitantes.");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.obtenerConfiguracion());
    }

    @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Configuracion> guardar(Authentication authentication,
                                                 @RequestBody GuardarConfiguracionRequest request) {
        User actor = guard.requireTabAccess(authentication, ModuloSistema.ADMINISTRACION_GLOBAL, TAB, 2,
                "No tiene permiso para modificar la configuracion del registro de visitantes.");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.guardarConfiguracion(request, actor.getUsername()));
    }

    @ExceptionHandler({IllegalArgumentException.class, HttpMessageNotReadableException.class})
    public ResponseEntity<ErrorResponse> solicitudInvalida() {
        return error(HttpStatus.BAD_REQUEST, "Configuracion invalida",
                "Revise los campos y sus longitudes. Para habilitar, complete responsable, contacto, telefono y politica.");
    }

    @ExceptionHandler({OptimisticLockingFailureException.class, OptimisticLockException.class})
    public ResponseEntity<ErrorResponse> conflictoConcurrente() {
        return error(HttpStatus.CONFLICT, "Configuracion modificada",
                "Otra persona modifico la configuracion. Vuelva a consultarla antes de guardar.");
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> operacionRechazada(ResponseStatusException cause) {
        if (cause.getStatusCode().value() == 409) return conflictoConcurrente();
        if (cause.getStatusCode().value() == 401 || cause.getStatusCode().value() == 403) {
            return ResponseEntity.status(cause.getStatusCode()).cacheControl(CacheControl.noStore())
                    .body(new ErrorResponse("Acceso no autorizado", "No tiene permiso para esta operacion."));
        }
        return error(HttpStatus.SERVICE_UNAVAILABLE, "Configuracion no disponible",
                "No fue posible consultar o guardar la configuracion de visitantes.");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> operacionNoDisponible() {
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "Configuracion no disponible",
                "No fue posible consultar o guardar la configuracion de visitantes.");
    }

    private static ResponseEntity<ErrorResponse> error(HttpStatus status, String titulo, String mensaje) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(new ErrorResponse(titulo, mensaje));
    }
}
