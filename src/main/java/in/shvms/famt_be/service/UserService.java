package in.shvms.famt_be.service;

import in.shvms.famt_be.entity.AuditLog;
import in.shvms.famt_be.entity.User;
import in.shvms.famt_be.entity.UserRole;
import in.shvms.famt_be.entity.UserStatus;
import in.shvms.famt_be.repositories.mongo.AuditLogRepository;
import in.shvms.famt_be.repositories.mongo.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Accounts and the journey that activates them.
 *
 * <p>There are exactly two ways an account comes into being. The first admin of
 * a tenant registers themselves and is active at once. Everyone else is invited
 * by that admin and walks the journey: PENDING_PIN, then PENDING_PASSWORD once
 * the emailed OTP is verified, then ACTIVE once they choose a password.
 *
 * <p>The account-lockout code that used to live here counted failed attempts
 * into fields nothing read, on a path the real login never called, and
 * {@code isAccountNonLocked()} returned a hardcoded true regardless. It is
 * removed rather than left to look like a protection that exists.
 */
@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepo;
    private final AuditLogRepository auditLogRepo;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int OTP_VALIDITY_MINUTES = 10;
    private static final int PASSWORD_TOKEN_VALIDITY_MINUTES = 15;

    private void logAudit(String tenantId, String userId, String action, String entityType,
                          String entityId, Map<String, Object> details) {
        auditLogRepo.save(new AuditLog(
                null, tenantId, LocalDateTime.now(), userId,
                action, entityType, entityId, details, null));
    }

    private String generateRandomPin() {
        return String.format("%06d", RANDOM.nextInt(1_000_000));
    }

    /** A URL-safe single-use token with enough entropy not to be guessed. */
    private String generateOneTimeToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    // ---------------------------------------------------------------- creation

    /**
     * Registers the founding administrator of a tenant.
     *
     * <p>Public by necessity - nobody can be authenticated in a tenant that has
     * no users yet - so it refuses once an admin exists. Without that check any
     * passer-by could register a second admin into someone else's tenant and
     * take it over. Later admins are promoted from members by an existing admin.
     */
    public User registerAdmin(String tenantId, String username, String password) {
        if (userRepo.existsByTenantIdAndRole(tenantId, UserRole.ADMIN)) {
            throw new IllegalStateException(
                    "This tenant already has an administrator. Ask them to invite you.");
        }
        if (userRepo.findByUsername(username).isPresent()) {
            throw new IllegalArgumentException("Username already exists");
        }
        validatePasswordStrength(password);

        User admin = new User(
                null, tenantId, username, passwordEncoder.encode(password),
                UserRole.ADMIN, UserStatus.ACTIVE,
                null, null, null);

        User saved = userRepo.save(admin);
        logAudit(tenantId, saved.getId(), "REGISTER_ADMIN", "User", saved.getId(),
                Map.of("username", saved.getUsername()));
        return saved;
    }

    /**
     * Invites a family member. They receive a PIN by email and are inert until
     * they complete the activation journey with it.
     */
    public User inviteMember(String tenantId, String actingUserId, String email, String displayName) {
        if (userRepo.findByUsername(email).isPresent()) {
            throw new IllegalArgumentException("Email already exists");
        }

        String pin = generateRandomPin();
        User member = new User(
                null, tenantId, email, passwordEncoder.encode(pin),
                UserRole.MEMBER, UserStatus.PENDING_PIN,
                null, null, null);

        User saved = userRepo.save(member);

        try {
            emailService.sendWelcomeEmail(email, displayName, pin);
        } catch (Exception e) {
            userRepo.delete(saved);
            throw new RuntimeException("Failed to send welcome email. User creation rolled back.", e);
        }

        logAudit(tenantId, actingUserId, "INVITE_MEMBER", "User", saved.getId(),
                Map.of("username", saved.getUsername(), "role", saved.getRole()));
        return saved;
    }

    // ------------------------------------------------------- activation journey

    /** Step one: trade the emailed PIN for an OTP. */
    public Map<String, Object> initiateFirstTimeLogin(String email, String pin) {
        User user = userRepo.findByUsername(email)
                .orElseThrow(() -> new IllegalArgumentException("Invalid credentials"));

        if (user.getStatus() != UserStatus.PENDING_PIN) {
            throw new IllegalStateException(
                    "This account has already been activated. Please use regular login.");
        }
        if (!passwordEncoder.matches(pin, user.getPassword())) {
            throw new IllegalArgumentException("Invalid credentials");
        }

        String otp = emailService.generateOTP();
        user.setVerificationToken(passwordEncoder.encode(otp));
        user.setTokenExpiry(LocalDateTime.now().plusMinutes(OTP_VALIDITY_MINUTES));
        userRepo.save(user);

        emailService.sendOTPEmail(email, otp, email);
        logAudit(user.getTenantId(), user.getId(), "INITIATE_FIRST_LOGIN", "User", user.getId(),
                Map.of("email", email));

        return Map.of(
                "message", "OTP sent to your email",
                "email", email,
                "expiresIn", OTP_VALIDITY_MINUTES + " minutes");
    }

    /**
     * Step two: verify the OTP and hand back a single-use token.
     *
     * <p>That token is what step three requires. Previously step three trusted
     * an {@code emailVerified} flag alone, so once anybody's OTP had been
     * verified, anybody who knew the address could set that account's password.
     */
    public Map<String, Object> verifyOTP(String email, String otp) {
        User user = userRepo.findByUsername(email)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        if (user.getStatus() != UserStatus.PENDING_PIN) {
            throw new IllegalStateException("This account has already been activated.");
        }
        if (!user.hasUsableToken()) {
            throw new IllegalStateException("No verification in progress, or the OTP has expired. "
                    + "Please request a new one.");
        }
        if (!passwordEncoder.matches(otp, user.getVerificationToken())) {
            throw new IllegalArgumentException("Invalid OTP");
        }

        String passwordToken = generateOneTimeToken();
        user.setStatus(UserStatus.PENDING_PASSWORD);
        user.setVerificationToken(passwordEncoder.encode(passwordToken));
        user.setTokenExpiry(LocalDateTime.now().plusMinutes(PASSWORD_TOKEN_VALIDITY_MINUTES));
        userRepo.save(user);

        logAudit(user.getTenantId(), user.getId(), "EMAIL_VERIFIED", "User", user.getId(),
                Map.of("email", email));

        return Map.of(
                "message", "Email verified successfully. Please set your password.",
                "email", email,
                "passwordToken", passwordToken,
                "expiresIn", PASSWORD_TOKEN_VALIDITY_MINUTES + " minutes");
    }

    /** Sends a fresh OTP to an account still waiting on one. */
    public Map<String, Object> resendOTP(String email) {
        User user = userRepo.findByUsername(email)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        switch (user.getStatus()) {
            case ACTIVE -> throw new IllegalStateException("This account has already been activated.");
            case PENDING_PASSWORD -> throw new IllegalStateException(
                    "Email already verified. Please set your password.");
            case PENDING_PIN -> { /* the only case that may proceed */ }
        }

        String otp = emailService.generateOTP();
        user.setVerificationToken(passwordEncoder.encode(otp));
        user.setTokenExpiry(LocalDateTime.now().plusMinutes(OTP_VALIDITY_MINUTES));
        userRepo.save(user);

        emailService.sendOTPEmail(email, otp, email);
        logAudit(user.getTenantId(), user.getId(), "RESEND_OTP", "User", user.getId(),
                Map.of("email", email));

        return Map.of(
                "message", "New OTP sent to your email",
                "email", email,
                "expiresIn", OTP_VALIDITY_MINUTES + " minutes");
    }

    /** Step three: spend the single-use token to choose a password. */
    public Map<String, Object> setNewPassword(String email, String passwordToken, String newPassword) {
        User user = userRepo.findByUsername(email)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        if (user.getStatus() != UserStatus.PENDING_PASSWORD) {
            throw new IllegalStateException(
                    "This account is not awaiting a password. Verify your email first.");
        }
        if (passwordToken == null || passwordToken.isBlank()) {
            throw new IllegalArgumentException("The token issued by verify-otp is required");
        }
        if (!user.hasUsableToken() || !passwordEncoder.matches(passwordToken, user.getVerificationToken())) {
            throw new SecurityException("That token is invalid or has expired. Verify your email again.");
        }

        validatePasswordStrength(newPassword);

        user.setPassword(passwordEncoder.encode(newPassword));
        user.setStatus(UserStatus.ACTIVE);
        user.setVerificationToken(null);
        user.setTokenExpiry(null);
        user.setLastLoginAt(LocalDateTime.now());
        userRepo.save(user);

        emailService.sendPasswordResetConfirmation(email, email);
        logAudit(user.getTenantId(), user.getId(), "ACCOUNT_ACTIVATED", "User", user.getId(),
                Map.of("email", email));

        return Map.of(
                "message", "Password set successfully. Your account is now active.",
                "email", email);
    }

    private void validatePasswordStrength(String password) {
        if (password == null || password.length() < 8) {
            throw new IllegalArgumentException("Password must be at least 8 characters long");
        }
        boolean hasUpper = password.chars().anyMatch(Character::isUpperCase);
        boolean hasLower = password.chars().anyMatch(Character::isLowerCase);
        boolean hasDigit = password.chars().anyMatch(Character::isDigit);
        boolean hasSpecial = password.chars().anyMatch(ch -> "!@#$%^&*()_+-=[]{}|;:,.<>?".indexOf(ch) >= 0);

        if (!hasUpper || !hasLower || !hasDigit || !hasSpecial) {
            throw new IllegalArgumentException("Password must contain at least one uppercase letter, "
                    + "one lowercase letter, one digit, and one special character");
        }
    }

    // ------------------------------------------------------------------ queries

    public Optional<User> getUserById(String tenantId, String id) {
        return userRepo.findByTenantIdAndId(tenantId, id);
    }

    public Optional<User> getUserByUsername(String username) {
        return userRepo.findByUsername(username);
    }

    public List<User> getAllUsers(String tenantId) {
        return userRepo.findAllByTenantId(tenantId);
    }

    // ----------------------------------------------------------------- mutation

    /**
     * Changes a member's role or status. Admin-only at the controller.
     *
     * <p>Refuses to remove the tenant's last administrator, which would leave
     * nobody able to invite or manage anyone.
     */
    public User updateUser(String tenantId, String actingUserId, String id,
                           UserRole newRole, UserStatus newStatus) {
        User user = userRepo.findByTenantIdAndId(tenantId, id)
                .orElseThrow(() -> new RuntimeException("User not found"));

        UserRole oldRole = user.getRole();
        UserStatus oldStatus = user.getStatus();

        if (newRole != null && newRole != oldRole) {
            if (oldRole == UserRole.ADMIN && isLastAdmin(tenantId, id)) {
                throw new IllegalStateException(
                        "This is the tenant's only administrator; promote someone else first.");
            }
            user.setRole(newRole);
        }
        if (newStatus != null) {
            user.setStatus(newStatus);
        }

        User saved = userRepo.save(user);
        logAudit(tenantId, actingUserId, "UPDATE", "User", saved.getId(), Map.of(
                "oldValues", Map.of("role", oldRole, "status", oldStatus),
                "newValues", Map.of("role", saved.getRole(), "status", saved.getStatus())));
        return saved;
    }

    public void deleteUser(String tenantId, String actingUserId, String id) {
        User user = userRepo.findByTenantIdAndId(tenantId, id)
                .orElseThrow(() -> new RuntimeException("User not found"));

        if (user.isAdmin() && isLastAdmin(tenantId, id)) {
            throw new IllegalStateException(
                    "This is the tenant's only administrator and cannot be removed.");
        }

        userRepo.delete(user);
        logAudit(tenantId, actingUserId, "DELETE", "User", id,
                Map.of("deletedUser", user.getUsername()));
    }

    private boolean isLastAdmin(String tenantId, String userId) {
        return userRepo.findAllByTenantIdAndRole(tenantId, UserRole.ADMIN).stream()
                .noneMatch(admin -> !admin.getId().equals(userId));
    }
}
