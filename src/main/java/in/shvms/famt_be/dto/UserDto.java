package in.shvms.famt_be.dto;

import in.shvms.famt_be.entity.User;
import in.shvms.famt_be.entity.UserRole;
import in.shvms.famt_be.entity.UserStatus;

import java.time.LocalDateTime;

/**
 * What the API is willing to say about a user.
 *
 * <p>The controllers used to serialise the {@link User} entity directly, which
 * put its BCrypt hash and verification token in every response - including the
 * tenant-wide listing. This record has no field for either, so they cannot leak
 * however carelessly it is returned. That is the point of it: masking the
 * entity's password was a step the caller had to remember, and one caller
 * forgot.
 */
public record UserDto(
        String id,
        String tenantId,
        String username,
        UserRole role,
        UserStatus status,
        LocalDateTime lastLoginAt
) {
    public static UserDto from(User user) {
        return new UserDto(
                user.getId(),
                user.getTenantId(),
                user.getUsername(),
                user.getRole(),
                user.getStatus(),
                user.getLastLoginAt()
        );
    }
}
