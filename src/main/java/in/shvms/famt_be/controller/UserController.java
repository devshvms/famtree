package in.shvms.famt_be.controller;

import in.shvms.famt_be.config.SecurityContextHelper;
import in.shvms.famt_be.dto.UserDto;
import in.shvms.famt_be.entity.UserRole;
import in.shvms.famt_be.entity.UserStatus;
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
 * Reading and administering the accounts inside one tenant.
 *
 * <p>This controller predated the security rewrite and trusted everything. It
 * had no authorization at all, so any authenticated user of any tenant could
 * read, re-role or delete any other; it took the tenant from the path variable
 * without checking it against the caller's token; it served the {@code User}
 * entity complete with BCrypt hash and verification token; and its acting-user
 * id was the literal string {@code "system"}, so the audit log recorded nothing
 * useful about who did what.
 *
 * <p>Two endpoints are gone rather than fixed. {@code POST /register} took the
 * role set straight from the request body, which let any caller mint an
 * administrator in any tenant - {@code /api/auth/register-admin} and
 * {@code /api/auth/create-standard-user} are the supported ways in, and they
 * check. {@code POST /authenticate} returned the string
 * "Authentication successful! JWT Token Placeholder" and never issued a token;
 * {@code /api/auth/login} is the real one.
 */
@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
@Tag(name = "Users", description = "Account administration within a tenant")
@SecurityRequirement(name = "bearerAuth")
public class UserController {

    private final UserService userService;
    private final SecurityContextHelper securityContext;

    /** The path's tenant is a claim, not a credential; the token decides. */
    private void validateTenantAccess(String tenantId) {
        if (!tenantId.equals(securityContext.getCurrentTenantId())) {
            throw new SecurityException("Access denied: tenant ID mismatch");
        }
    }

    @GetMapping("/me")
    @Operation(summary = "Current user", description = "The account behind the supplied token")
    public ResponseEntity<?> getCurrentUser() {
        try {
            return userService.getUserByUsername(securityContext.getCurrentUsername())
                    .map(user -> ResponseEntity.ok((Object) UserDto.from(user)))
                    .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).build());
        } catch (RuntimeException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/tenants/{tenantId}")
    @Operation(summary = "List users", description = "Every account in the tenant; administrators only")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> getAllUsers(@PathVariable String tenantId) {
        try {
            validateTenantAccess(tenantId);
            List<UserDto> users = userService.getAllUsers(tenantId).stream()
                    .map(UserDto::from)
                    .toList();
            return ResponseEntity.ok(users);
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/tenants/{tenantId}/{id}")
    @Operation(summary = "Get user", description = "One account in the tenant; administrators only")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> getUserById(@PathVariable String tenantId, @PathVariable String id) {
        try {
            validateTenantAccess(tenantId);
            return userService.getUserById(tenantId, id)
                    .map(user -> ResponseEntity.ok((Object) UserDto.from(user)))
                    .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).build());
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", e.getMessage()));
        }
    }

    @PutMapping("/tenants/{tenantId}/{id}")
    @Operation(summary = "Update a user's role or status", description = "Administrators only")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> updateUser(
            @PathVariable String tenantId,
            @PathVariable String id,
            @RequestBody UpdateUserRequest request) {
        try {
            validateTenantAccess(tenantId);
            return ResponseEntity.ok(UserDto.from(userService.updateUser(
                    tenantId,
                    securityContext.getCurrentUserId(),
                    id,
                    request.role(),
                    request.status())));
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", e.getMessage()));
        } catch (IllegalStateException | IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (RuntimeException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
        }
    }

    @DeleteMapping("/tenants/{tenantId}/{id}")
    @Operation(summary = "Delete user", description = "Administrators only")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> deleteUser(@PathVariable String tenantId, @PathVariable String id) {
        try {
            validateTenantAccess(tenantId);
            userService.deleteUser(tenantId, securityContext.getCurrentUserId(), id);
            return ResponseEntity.noContent().build();
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", e.getMessage()));
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (RuntimeException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * Only a role and a status, both optional. The old endpoint took a
     * {@code Map<String, Object>} and cast blindly, so a malformed body became
     * a ClassCastException and a 500.
     */
    public record UpdateUserRequest(UserRole role, UserStatus status) {
    }
}
