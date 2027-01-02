package in.shvms.famt_be.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;

/**
 * An account in one family's tenant.
 *
 * <p>Deliberately small. A user has one role, one status, and a credential.
 * The previous version carried a {@code Set<UserRole>} that never held more
 * than one element, three booleans that encoded the activation journey between
 * them, and three fields for an account-lockout feature that was never wired
 * up ({@code failedLoginAttempts}, {@code accountLockedUntil}) or never read
 * ({@code passwordLastChangedAt}). All of that is gone.
 *
 * <p>{@code password} holds a BCrypt hash throughout: first of the invitation
 * PIN, then of whatever the member chooses. {@code verificationToken} is reused
 * across the journey - it is the OTP while the account awaits verification, and
 * then the single-use token that authorises exactly one password change.
 */
@Document(collection = "users")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class User {

    @Id
    private String id;

    @NonNull
    private String tenantId;

    /** The user's email address; also their login name. */
    @NonNull
    @Indexed(unique = true)
    private String username;

    /** BCrypt hash - never a PIN, password or token in the clear. */
    @NonNull
    private String password;

    @NonNull
    private UserRole role;

    @NonNull
    private UserStatus status;

    /** OTP while verifying, then the one-time password-change token. */
    private String verificationToken;

    private LocalDateTime tokenExpiry;

    private LocalDateTime lastLoginAt;

    public boolean isAdmin() {
        return role == UserRole.ADMIN;
    }

    public boolean hasUsableToken() {
        return verificationToken != null
                && tokenExpiry != null
                && tokenExpiry.isAfter(LocalDateTime.now());
    }
}
