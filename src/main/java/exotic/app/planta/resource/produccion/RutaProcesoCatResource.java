package exotic.app.planta.resource.produccion;

import exotic.app.planta.dto.ErrorResponse;
import exotic.app.planta.model.users.ModuloSistema;
import exotic.app.planta.security.ModuleTabAccessGuard;
import exotic.app.planta.service.produccion.RutaProcesoCatService;
import exotic.app.planta.service.produccion.RutaProcesoCatService.ProcesoRutaOptionDTO;
import exotic.app.planta.service.produccion.RutaProcesoCatService.RutaProcesoCatDTO;
import exotic.app.planta.service.produccion.RutaProcesoCatService.RutaProcesoLayoutUpdateDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/ruta-proceso-cat")
@RequiredArgsConstructor
@Slf4j
public class RutaProcesoCatResource {

    private static final String TAB_PARAMETROS_POR_CATEGORIA = "PARAMETROS_POR_CATEGORIA";

    private final RutaProcesoCatService rutaProcesoCatService;
    private final ModuleTabAccessGuard accessGuard;

    @GetMapping("/{categoriaId}/semiterminados-catalogo")
    public ResponseEntity<Page<RutaProcesoCatService.SemiterminadoRutaCatalogoDTO>> getSemiterminadosCatalogo(
            Authentication authentication, @PathVariable int categoriaId,
            @RequestParam RutaProcesoCatService.RolSemiterminado rol,
            @RequestParam(defaultValue = "NAME_CONTAINS") RutaProcesoCatService.SearchMode searchMode,
            @RequestParam(defaultValue = "") String search,
            @RequestParam(defaultValue = "ALL") RutaProcesoCatService.FabricacionFilter fabricacionFilter,
            Pageable pageable) {
        requirePlanningAccess(authentication);
        try {
            return ResponseEntity.ok(rutaProcesoCatService.getSemiterminadosCatalogo(
                    categoriaId, rol, searchMode, search, fabricacionFilter, pageable));
        } catch (IllegalArgumentException exception) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, exception.getMessage());
        }
    }

    @GetMapping("/{categoriaId}/semiterminados-candidatos")
    public ResponseEntity<List<RutaProcesoCatService.SemiterminadoRutaOptionDTO>> getSemiterminadosCandidatos(
            Authentication authentication, @PathVariable int categoriaId,
            @RequestParam(required = false) String search) {
        requirePlanningAccess(authentication);
        try {
            return ResponseEntity.ok(rutaProcesoCatService.getSemiterminadosCandidatos(categoriaId, search));
        } catch (IllegalArgumentException exception) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, exception.getMessage());
        }
    }

    @GetMapping("/procesos-disponibles")
    public ResponseEntity<Page<ProcesoRutaOptionDTO>> getProcesosDisponibles(
            Authentication authentication,
            @RequestParam(required = false) String search,
            Pageable pageable
    ) {
        requirePlanningAccess(authentication);
        return ResponseEntity.ok(rutaProcesoCatService.getProcesosDisponibles(search, pageable));
    }

    @GetMapping("/{categoriaId}")
    public ResponseEntity<RutaProcesoCatDTO> getRutaByCategoria(@PathVariable int categoriaId) {
        RutaProcesoCatDTO ruta = rutaProcesoCatService.getRutaByCategoria(categoriaId);
        if (ruta == null) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.ok(ruta);
    }

    @GetMapping("/{categoriaId}/versiones")
    public ResponseEntity<List<RutaProcesoCatDTO>> getVersionesByCategoria(@PathVariable int categoriaId) {
        return ResponseEntity.ok(rutaProcesoCatService.getVersionesByCategoria(categoriaId));
    }

    @GetMapping("/{categoriaId}/versiones/{versionId}")
    public ResponseEntity<RutaProcesoCatDTO> getVersionByCategoria(
            @PathVariable int categoriaId,
            @PathVariable Long versionId) {
        RutaProcesoCatDTO ruta = rutaProcesoCatService.getVersionByCategoria(categoriaId, versionId);
        if (ruta == null) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.ok(ruta);
    }

    @PostMapping("/save_ruprocat")
    public ResponseEntity<?> saveRuta(Authentication authentication, @RequestBody RutaProcesoCatDTO dto) {
        Integer categoriaId = dto != null ? dto.getCategoriaId() : null;
        try {
            requirePlanningAccess(authentication);
            if (dto == null) {
                throw new IllegalArgumentException("La ruta de proceso no puede estar vacía.");
            }

            String username = authentication != null && authentication.isAuthenticated()
                    ? authentication.getName()
                    : null;
            RutaProcesoCatDTO saved = rutaProcesoCatService.saveRuta(dto.getCategoriaId(), dto, username);
            return ResponseEntity.created(URI.create("/api/ruta-proceso-cat/" + dto.getCategoriaId())).body(saved);
        } catch (IllegalArgumentException e) {
            log.warn("Ruta de proceso inválida para categoria {}: {}", categoriaId, e.getMessage());
            return ResponseEntity.badRequest()
                    .body(new ErrorResponse("Ruta de proceso inválida", e.getMessage()));
        } catch (IllegalStateException e) {
            log.warn("Conflicto al versionar ruta de proceso para categoria {}: {}", categoriaId, e.getMessage());
            return ResponseEntity.status(409)
                    .body(new ErrorResponse("Conflicto al versionar ruta de proceso", e.getMessage()));
        }
    }

    @PatchMapping("/{categoriaId}/versiones/{versionId}/layout")
    public ResponseEntity<?> updateLayout(
            Authentication authentication,
            @PathVariable int categoriaId,
            @PathVariable Long versionId,
            @RequestBody RutaProcesoLayoutUpdateDTO dto
    ) {
        try {
            requirePlanningAccess(authentication);
            String username = authentication != null && authentication.isAuthenticated()
                    ? authentication.getName()
                    : null;
            return ResponseEntity.ok(
                    rutaProcesoCatService.updateLayout(categoriaId, versionId, dto, username));
        } catch (IllegalArgumentException e) {
            log.warn("Disposición visual inválida para categoria {}, versión {}: {}",
                    categoriaId, versionId, e.getMessage());
            return ResponseEntity.badRequest()
                    .body(new ErrorResponse("Disposición visual inválida", e.getMessage()));
        } catch (IllegalStateException e) {
            log.warn("Conflicto al actualizar disposición para categoria {}, versión {}: {}",
                    categoriaId, versionId, e.getMessage());
            return ResponseEntity.status(409)
                    .body(new ErrorResponse("Conflicto al actualizar disposición", e.getMessage()));
        }
    }

    @DeleteMapping("/{categoriaId}")
    public ResponseEntity<?> deleteRuta(Authentication authentication, @PathVariable int categoriaId) {
        try {
            requirePlanningAccess(authentication);
            rutaProcesoCatService.deleteRuta(categoriaId);
            return ResponseEntity.noContent().build();
        } catch (IllegalStateException e) {
            log.warn("Conflicto al retirar ruta vigente para categoria {}: {}", categoriaId, e.getMessage());
            return ResponseEntity.status(409)
                    .body(new ErrorResponse("Conflicto al retirar ruta vigente", e.getMessage()));
        }
    }

    @GetMapping("/exists-batch")
    public ResponseEntity<Map<Integer, Boolean>> checkRoutesExist(
            @RequestParam List<Integer> categoriaIds) {
        return ResponseEntity.ok(rutaProcesoCatService.checkRoutesExist(categoriaIds));
    }

    private void requirePlanningAccess(Authentication authentication) {
        accessGuard.requireTabAccess(
                authentication,
                ModuloSistema.PRODUCCION,
                TAB_PARAMETROS_POR_CATEGORIA,
                3,
                "No tiene permisos suficientes para administrar las rutas por categoria."
        );
    }
}
