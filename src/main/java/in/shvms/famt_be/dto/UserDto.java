package in.shvms.famt_be.dto;

import in.shvms.famt_be.entity.User;
import in.shvms.famt_be.entity.UserRole;

import java.time.LocalDateTime;
import java.util.Set;

/**
 * What the API reveals about a user. The entity itself must not be returned:
 * it carries the password hash and the verification token.
 */
public record UserDto(
        String id,
        String tenantId,
        String username,
        String displayName,
        Set<UserRole> roles,
        boolean isActive,
        boolean emailVerified,
        boolean firstTimeLogin,
        LocalDateTime lastLoginAt
) {
    public static UserDto from(User user) {
        return new UserDto(user.getId(), user.getTenantId(), user.getUsername(), user.getDisplayName(),
                user.getRoles(), user.isActive(), user.isEmailVerified(), user.isFirstTimeLogin(),
                user.getLastLoginAt());
    }
}
