// src/main/java/lacosmetics/planta/lacmanufacture/resource/UserManagementResource.java
package exotic.app.planta.resource.users;

import exotic.app.planta.model.users.ModuloSistema;
import exotic.app.planta.model.users.User;
import exotic.app.planta.model.users.dto.AssignModuloAccesoRequest;
import exotic.app.planta.model.users.dto.SearchUserDTO;
import exotic.app.planta.model.users.dto.UpdateUserAccesosRequest;
import exotic.app.planta.model.users.dto.UpdateUserInfoDTO;
import exotic.app.planta.model.users.dto.UserAssignmentStatusDTO;
import exotic.app.planta.security.ModuleTabAccessGuard;
import exotic.app.planta.service.users.UserManagementService;
import exotic.app.planta.service.users.UserOperationalCompatibilityService;
import exotic.app.planta.dto.IdentificacionCambioDTOs;
import exotic.app.planta.service.commons.IdentificacionVinculadaService.ConflictoIdentificacion;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/usuarios")
@RequiredArgsConstructor
public class UserManagementResource {

    private final UserManagementService userManagementService;
    private final UserOperationalCompatibilityService userOperationalCompatibilityService;
    private final ModuleTabAccessGuard accessGuard;

    @GetMapping
    public ResponseEntity<List<User>> getAllUsers() {
        List<User> users = userManagementService.getAllUsers();
        users.forEach(user -> user.setPassword(""));
        return ResponseEntity.ok(users);
    }

    @PostMapping
    public ResponseEntity<User> createUser(Authentication authentication, @RequestBody User user) {
        User actor = requireUserManagementAccess(authentication);
        User created = userManagementService.createUser(user, actor);
        created.setPassword("");
        return ResponseEntity.created(URI.create("/usuarios/" + created.getId())).body(created);
    }

    @PutMapping("/{userId}")
    public ResponseEntity<User> updateUser(
            Authentication authentication, @PathVariable Long userId, @RequestBody User user) {
        requireUserManagementAccess(authentication);
        User updated = userManagementService.updateUser(userId, user);
        updated.setPassword("");
        return ResponseEntity.ok(updated);
    }

    @PatchMapping("/{userId}/info")
    public ResponseEntity<User> patchUserInfo(
            Authentication authentication,
            @PathVariable Long userId,
            @RequestBody UpdateUserInfoDTO dto) {
        User actor = requireUserManagementAccess(authentication);
        User updated = userManagementService.patchUserInfo(userId, dto, actor);
        updated.setPassword("");
        return ResponseEntity.ok(updated);
    }

    @DeleteMapping("/{userId}")
    public ResponseEntity<?> deleteUser(Authentication authentication, @PathVariable Long userId) {
        requireUserManagementAccess(authentication);
        try {
            userManagementService.deleteUser(userId);
            return ResponseEntity.noContent().build();
        } catch (RuntimeException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(e.getMessage());
        }
    }

    @PutMapping("/{userId}/deactivate")
    public ResponseEntity<?> deactivateUser(Authentication authentication, @PathVariable Long userId) {
        requireUserManagementAccess(authentication);
        try {
            User updated = userManagementService.deactivateUser(userId);
            updated.setPassword("");
            return ResponseEntity.ok(updated);
        } catch (RuntimeException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(e.getMessage());
        }
    }

    @PutMapping("/{userId}/activate")
    public ResponseEntity<?> activateUser(Authentication authentication, @PathVariable Long userId) {
        requireUserManagementAccess(authentication);
        try {
            User updated = userManagementService.activateUser(userId);
            updated.setPassword("");
            return ResponseEntity.ok(updated);
        } catch (RuntimeException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(e.getMessage());
        }
    }

    @DeleteMapping("/{userId}/modulo-accesos/{moduloAccesoId}")
    public ResponseEntity<User> removeModuloAccesoFromUser(
            Authentication authentication,
            @PathVariable Long userId,
            @PathVariable Long moduloAccesoId) {
        requireUserManagementAccess(authentication);
        User updated = userManagementService.removeModuloAccesoFromUser(userId, moduloAccesoId);
        updated.setPassword("");
        return ResponseEntity.ok(updated);
    }

    @PostMapping("/{userId}/modulo-accesos")
    public ResponseEntity<User> assignModuloAcceso(
            Authentication authentication,
            @PathVariable Long userId,
            @RequestBody AssignModuloAccesoRequest request) {
        requireUserManagementAccess(authentication);
        User updated = userManagementService.assignModuloAcceso(userId, request);
        updated.setPassword("");
        return ResponseEntity.ok(updated);
    }

    @PutMapping("/{userId}/accesos")
    public ResponseEntity<User> replaceUserAccesos(
            Authentication authentication,
            @PathVariable Long userId,
            @RequestBody UpdateUserAccesosRequest request) {
        requireUserManagementAccess(authentication);
        User updated = userManagementService.replaceUserAccesos(userId, request);
        updated.setPassword("");
        return ResponseEntity.ok(updated);
    }

    @GetMapping("/{userId}/assignment-status")
    public ResponseEntity<UserAssignmentStatusDTO> getUserAssignmentStatus(
            @PathVariable Long userId,
            @RequestParam(required = false) Integer excludeAreaId) {
        return ResponseEntity.ok(userOperationalCompatibilityService.buildAssignmentStatus(userId, excludeAreaId));
    }

    @GetMapping("/filter")
    public ResponseEntity<List<User>> getUsersByEstado(@RequestParam int estado) {
        List<User> users = userManagementService.getUsersByEstado(estado);
        users.forEach(user -> user.setPassword(""));
        return ResponseEntity.ok(users);
    }

    @PostMapping("/search_by_dto")
    public ResponseEntity<List<User>> searchUserbyDTO(
            @RequestBody SearchUserDTO searchUserDTO,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {

        List<User> users = userManagementService.searchUser_by_DTO(searchUserDTO, page, size);
        users.forEach(user -> user.setPassword(""));
        return ResponseEntity.ok(users);
    }

    private User requireUserManagementAccess(Authentication authentication) {
        User actor = accessGuard.requireAnyTabAccess(
                authentication,
                ModuloSistema.USUARIOS,
                Map.of("GESTION_USUARIOS", 1, "MAIN", 1),
                "No tiene permisos para administrar usuarios y sus accesos."
        );
        if (actor.getEstado() != 1) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "El usuario no está activo.");
        }
        return actor;
    }

    @ExceptionHandler(ConflictoIdentificacion.class)
    public ResponseEntity<IdentificacionCambioDTOs.Error> identificacionRequiereRevision(ConflictoIdentificacion error) {
        return ResponseEntity.status(HttpStatus.CONFLICT).cacheControl(CacheControl.noStore()).body(error.getRespuesta());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<String> handleInvalidAssignment(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(exception.getMessage());
    }
}
