package exotic.app.planta.resource.rehumanos;

import exotic.app.planta.dto.ErrorResponse;
import exotic.app.planta.model.organizacion.personal.IntegrantePersonal;
import exotic.app.planta.model.organizacion.personal.dto.AsignacionCargoDTOs.*;
import exotic.app.planta.model.users.ModuloSistema;
import exotic.app.planta.model.users.User;
import exotic.app.planta.security.ModuleTabAccessGuard;
import exotic.app.planta.service.rehumanos.AsignacionCargoService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/integrantes-personal/asignacion-cargos")
@RequiredArgsConstructor
public class AsignacionCargoResource {
    private final AsignacionCargoService service;
    private final ModuleTabAccessGuard guard;

    @GetMapping("/cargos")
    public ResponseEntity<Catalogo> catalogo(Authentication authentication) {
        return sinCache(service.catalogo(actor(authentication, 1)));
    }

    @GetMapping("/trabajadores")
    public ResponseEntity<Page<Trabajador>> trabajadores(Authentication authentication,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "ACTIVO") String estado,
            @RequestParam(required = false) IntegrantePersonal.Departamento departamento,
            @RequestParam(required = false) String cargoId,
            @RequestParam(defaultValue = "TODOS") FiltroAsignacion asignacion,
            @RequestParam(required = false) Long empleadoId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        User actor = actor(authentication, 1);
        IntegrantePersonal.Estado filtroEstado;
        try { filtroEstado = "TODOS".equals(estado) ? null : IntegrantePersonal.Estado.valueOf(estado); }
        catch (IllegalArgumentException error) { throw new ResponseStatusException(BAD_REQUEST, "El estado debe ser ACTIVO, INACTIVO o TODOS."); }
        return sinCache(service.trabajadores(q, filtroEstado, departamento, cargoId, asignacion, empleadoId, page, size, actor));
    }

    @PostMapping("/lotes")
    public ResponseEntity<LoteResultado> lote(Authentication authentication, @RequestBody LoteRequest request) {
        return sinCache(service.aplicarLote(request, actor(authentication, 2)));
    }

    @GetMapping("/historial")
    public ResponseEntity<Page<Evento>> historial(Authentication authentication, @RequestParam Long empleadoId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size) {
        return sinCache(service.historial(empleadoId, page, size, actor(authentication, 1)));
    }

    private User actor(Authentication authentication, int nivel) {
        return guard.requireTabAccess(authentication, ModuloSistema.PERSONAL_PLANTA, "ASIGNACION_CARGOS", nivel,
                "No tiene acceso a Gestión Humana / Asignación de cargos.");
    }

    private static <T> ResponseEntity<T> sinCache(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> rechazada(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).cacheControl(CacheControl.noStore())
                .body(new ErrorResponse("No fue posible completar la operación", error.getReason()));
    }

    @ExceptionHandler({DataIntegrityViolationException.class, OptimisticLockingFailureException.class})
    public ResponseEntity<ErrorResponse> conflicto(RuntimeException error) {
        return ResponseEntity.status(CONFLICT).cacheControl(CacheControl.noStore())
                .body(new ErrorResponse("Cambio concurrente", "La asignación o capacidad cambió. Recargue y revise la selección."));
    }
}
