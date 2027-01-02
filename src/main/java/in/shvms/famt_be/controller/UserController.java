package in.shvms.famt_be.controller;

import in.shvms.famt_be.config.SecurityContextHelper;
import in.shvms.famt_be.dto.UserDto;
import in.shvms.famt_be.dto.requests.ChangePasswordRequest;
import in.shvms.famt_be.dto.requests.UpdateProfileRequest;
import in.shvms.famt_be.dto.requests.UpdateUserRequest;
import in.shvms.famt_be.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Own account ({@code /me}) for any signed-in user, and member management for
 * the family's admins. New members are created through
 * {@code POST /api/auth/create-standard-user}.
 */
@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
@Tag(name = "Users", description = "Own account and member management")
@SecurityRequirement(name = "bearerAuth")
public class UserController {

    private final UserService userService;
    private final SecurityContextHelper securityContext;

    private static ResponseEntity<Map<String, String>> notFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "User not found"));
    }

    private static ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }

    // ========== OWN ACCOUNT ==========

    @GetMapping("/me")
    @Operation(summary = "Get own account")
    public ResponseEntity<?> getMe() {
        return ResponseEntity.ok(UserDto.from(securityContext.getCurrentUserDetails().getUser()));
    }

    @PutMapping("/me")
    @Operation(summary = "Update own display name")
    public ResponseEntity<?> updateMe(@RequestBody UpdateProfileRequest request) {
        try {
            return ResponseEntity.ok(UserDto.from(userService.updateDisplayName(
                    securityContext.getCurrentTenantId(), securityContext.getCurrentUserId(),
                    request.displayName())));
        } catch (IllegalArgumentException e) {
            return badRequest(e);
        }
    }

    @PostMapping("/me/password")
    @Operation(summary = "Change own password")
    public ResponseEntity<?> changePassword(@RequestBody ChangePasswordRequest request) {
        try {
            userService.changePassword(
                    securityContext.getCurrentTenantId(), securityContext.getCurrentUserId(),
                    request.currentPassword(), request.newPassword());
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException e) {
            return badRequest(e);
        }
    }

    // ========== MEMBER MANAGEMENT ==========

    @GetMapping("/tenants/{tenantId}")
    @Operation(summary = "Get all users in the family")
    @PreAuthorize("@tenantGuard.isAdmin(#p0)")
    public ResponseEntity<?> getAllUsers(@PathVariable String tenantId) {
        List<UserDto> users = userService.getAllUsers(tenantId).stream().map(UserDto::from).toList();
        return ResponseEntity.ok(users);
    }

    @GetMapping("/tenants/{tenantId}/{id}")
    @Operation(summary = "Get user by ID")
    @PreAuthorize("@tenantGuard.isAdmin(#p0)")
    public ResponseEntity<?> getUserById(@PathVariable String tenantId, @PathVariable String id) {
        var user = userService.getUserById(tenantId, id);
        return user.isPresent() ? ResponseEntity.ok(UserDto.from(user.get())) : notFound();
    }

    @PutMapping("/tenants/{tenantId}/{id}")
    @Operation(summary = "Update roles or activation")
    @PreAuthorize("@tenantGuard.isAdmin(#p0)")
    public ResponseEntity<?> updateUser(@PathVariable String tenantId, @PathVariable String id,
                                        @RequestBody UpdateUserRequest request) {
        try {
            return ResponseEntity.ok(UserDto.from(userService.updateUser(
                    tenantId, securityContext.getCurrentUserId(), id, request.roles(), request.isActive())));
        } catch (IllegalArgumentException e) {
            return badRequest(e);
        } catch (RuntimeException e) {
            return notFound();
        }
    }

    @DeleteMapping("/tenants/{tenantId}/{id}")
    @Operation(summary = "Remove a user")
    @PreAuthorize("@tenantGuard.isAdmin(#p0)")
    public ResponseEntity<?> deleteUser(@PathVariable String tenantId, @PathVariable String id) {
        try {
            userService.deleteUser(tenantId, securityContext.getCurrentUserId(), id);
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException e) {
            return badRequest(e);
        } catch (RuntimeException e) {
            return notFound();
        }
    }
}
