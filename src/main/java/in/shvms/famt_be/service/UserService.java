package in.shvms.famt_be.service;

import in.shvms.famt_be.entity.AuditLog;
import in.shvms.famt_be.entity.User;
import in.shvms.famt_be.entity.UserRole;
import in.shvms.famt_be.repositories.mongo.AuditLogRepository;
import in.shvms.famt_be.repositories.mongo.TenantRepository;
import in.shvms.famt_be.repositories.mongo.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepo;
    private final TenantRepository tenantRepo;
    private final AuditLogRepository auditLogRepo;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;
    
    private static final SecureRandom random = new SecureRandom();
    private static final int OTP_VALIDITY_MINUTES = 10;
    private static final int SETUP_VALIDITY_MINUTES = 15;
    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final int ACCOUNT_LOCK_MINUTES = 30;

    private void logAudit(String tenantId, String userId, String action, String entityType, String entityId, Map<String, Object> details) {
        AuditLog auditLog = new AuditLog(
                null,
                tenantId,
                LocalDateTime.now(),
                userId,
                action,
                entityType,
                entityId,
                details,
                null
        );
        auditLogRepo.save(auditLog);
    }

    /**
     * Generate a random 6-digit PIN
     */
    private String generateRandomPin() {
        return String.format("%06d", random.nextInt(1000000));
    }

    /**
     * Create TENANT_ADMIN user (existing functionality)
     */
    public User createUser(String tenantId, String actingUserId, String username, String password, Set<UserRole> roles) {
        if (userRepo.findByUsername(username).isPresent()) {
            throw new IllegalArgumentException("Username already exists");
        }
        
        User newUser = new User(
                null,
                tenantId,
                username,
                passwordEncoder.encode(password),
                roles,
                true, // Admin is active immediately
                true, // Email verified
                false, // Not first time login
                null,
                null,
                null,
                null,
                0,
                null,
                null // Display name, set from the profile page
        );
        
        User savedUser = userRepo.save(newUser);
        logAudit(tenantId, actingUserId, "CREATE", "User", savedUser.getId(), 
                Map.of("newUser", savedUser.getUsername(), "roles", savedUser.getRoles()));
        return savedUser;
    }

    /**
     * Registers the first admin of a family. This endpoint is public, so it must
     * refuse a tenant that already has users: otherwise anyone who learns a
     * tenant ID could make themselves its admin.
     */
    public User registerFirstAdmin(String tenantId, String username, String password) {
        if (!tenantRepo.existsById(tenantId)) {
            throw new IllegalArgumentException("Family not found");
        }
        if (userRepo.countByTenantId(tenantId) > 0) {
            throw new SecurityException("This family already has an admin. Ask them to invite you.");
        }
        validatePasswordStrength(password);
        return createUser(tenantId, "system", username, password, Set.of(UserRole.TENANT_ADMIN));
    }

    /**
     * Create STANDARD_USER with random PIN (NEW)
     * Only TENANT_ADMIN can call this
     */
    public User createStandardUser(String tenantId, String actingUserId, String email, String displayName) {
        if (userRepo.findByUsername(email).isPresent()) {
            throw new IllegalArgumentException("Email already exists");
        }
        
        // Generate random PIN
        String randomPin = generateRandomPin();
        
        User newUser = new User(
                null,
                tenantId,
                email, // username is email
                passwordEncoder.encode(randomPin), // Encode the PIN
                Set.of(UserRole.STANDARD_USER),
                false, // Not active until email verified and password set
                false, // Email not verified
                true, // First time login
                null, // No verification token yet
                null, // No token expiry yet
                null, // Never logged in
                null, // Password not changed yet
                0, // No failed attempts
                null, // Not locked
                displayName
        );
        
        User savedUser = userRepo.save(newUser);
        
        // Send welcome email with temporary PIN
        try {
            emailService.sendWelcomeEmail(email, displayName, randomPin);
        } catch (Exception e) {
            // If email fails, delete the user and throw exception
            userRepo.delete(savedUser);
            throw new RuntimeException("Failed to send welcome email. User creation rolled back.", e);
        }
        
        logAudit(tenantId, actingUserId, "CREATE_STANDARD_USER", "User", savedUser.getId(), 
                Map.of("newUser", savedUser.getUsername(), "roles", savedUser.getRoles()));
        
        return savedUser;
    }

    /**
     * First time login with PIN - generates OTP for email verification
     */
    public Map<String, Object> initiateFirstTimeLogin(String email, String pin) {
        User user = userRepo.findByUsername(email)
                .orElseThrow(() -> new IllegalArgumentException("Invalid credentials"));
        
        // Check if account is locked
        if (user.getAccountLockedUntil() != null && 
            user.getAccountLockedUntil().isAfter(LocalDateTime.now())) {
            throw new SecurityException("Account is locked. Please try again later.");
        }
        
        // Verify PIN
        if (!passwordEncoder.matches(pin, user.getPassword())) {
            handleFailedLogin(user);
            throw new IllegalArgumentException("Invalid credentials");
        }
        
        // Check if this is truly first time login
        if (!user.isFirstTimeLogin()) {
            throw new IllegalStateException("This account has already been activated. Please use regular login.");
        }
        
        // Generate OTP
        String otp = emailService.generateOTP();
        user.setVerificationToken(passwordEncoder.encode(otp));
        user.setTokenExpiry(LocalDateTime.now().plusMinutes(OTP_VALIDITY_MINUTES));
        user.setEmailVerified(false); // Restarting always asks for a fresh OTP
        // The failed-attempt counter is NOT reset here: the PIN alone must not
        // buy unlimited guesses at the OTP.
        userRepo.save(user);
        
        // Send OTP email
        emailService.sendOTPEmail(email, otp, email);
        
        logAudit(user.getTenantId(), user.getId(), "INITIATE_FIRST_LOGIN", "User", user.getId(), 
                Map.of("email", email));
        
        return Map.of(
                "message", "OTP sent to your email",
                "email", email,
                "expiresIn", OTP_VALIDITY_MINUTES + " minutes"
        );
    }

    /**
     * Verify OTP during first time login
     */
    public Map<String, Object> verifyOTP(String email, String otp) {
        User user = userRepo.findByUsername(email)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        
        // Verify token exists and not expired
        if (user.getVerificationToken() == null || user.getTokenExpiry() == null) {
            throw new IllegalStateException("No verification in progress. Please request a new OTP.");
        }
        
        if (LocalDateTime.now().isAfter(user.getTokenExpiry())) {
            throw new IllegalStateException("OTP has expired. Please request a new one.");
        }
        
        // Verify OTP. Six digits are guessable, so wrong codes count towards the lock.
        if (isLocked(user)) {
            throw new SecurityException("Account is locked. Please try again later.");
        }
        if (otp == null || !passwordEncoder.matches(otp, user.getVerificationToken())) {
            handleFailedLogin(user);
            throw new IllegalArgumentException("Invalid OTP");
        }
        
        // Mark email as verified, and issue a one-time token so that only the
        // person who entered the OTP can choose the password.
        String setupToken = UUID.randomUUID().toString();
        user.setEmailVerified(true);
        user.setVerificationToken(passwordEncoder.encode(setupToken));
        user.setTokenExpiry(LocalDateTime.now().plusMinutes(SETUP_VALIDITY_MINUTES));
        user.setFailedLoginAttempts(0);
        userRepo.save(user);
        
        logAudit(user.getTenantId(), user.getId(), "EMAIL_VERIFIED", "User", user.getId(), 
                Map.of("email", email));
        
        return Map.of(
                "message", "Email verified successfully. Please set your password.",
                "email", email,
                "setupToken", setupToken
        );
    }

    /**
     * Resend OTP if expired or not received
     */
    public Map<String, Object> resendOTP(String email) {
        User user = userRepo.findByUsername(email)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        
        if (!user.isFirstTimeLogin()) {
            throw new IllegalStateException("This account has already been activated.");
        }
        
        if (user.isEmailVerified()) {
            throw new IllegalStateException("Email already verified. Please set your password.");
        }
        
        // Generate new OTP
        String otp = emailService.generateOTP();
        user.setVerificationToken(passwordEncoder.encode(otp));
        user.setTokenExpiry(LocalDateTime.now().plusMinutes(OTP_VALIDITY_MINUTES));
        userRepo.save(user);
        
        // Send OTP email
        emailService.sendOTPEmail(email, otp, email);
        
        logAudit(user.getTenantId(), user.getId(), "RESEND_OTP", "User", user.getId(), 
                Map.of("email", email));
        
        return Map.of(
                "message", "New OTP sent to your email",
                "email", email,
                "expiresIn", OTP_VALIDITY_MINUTES + " minutes"
        );
    }

    /**
     * Set new password after email verification (first time login)
     */
    public Map<String, Object> setNewPassword(String email, String newPassword, String setupToken) {
        User user = userRepo.findByUsername(email)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        
        if (!user.isFirstTimeLogin()) {
            throw new IllegalStateException("This account has already been activated.");
        }
        
        if (!user.isEmailVerified()) {
            throw new IllegalStateException("Please verify your email first.");
        }

        if (user.getVerificationToken() == null || user.getTokenExpiry() == null
                || LocalDateTime.now().isAfter(user.getTokenExpiry())) {
            throw new IllegalStateException("Your setup session has expired. Please start again with your PIN.");
        }
        if (setupToken == null || !passwordEncoder.matches(setupToken, user.getVerificationToken())) {
            throw new IllegalArgumentException("Invalid setup session. Please start again with your PIN.");
        }
        
        // Validate password strength
        validatePasswordStrength(newPassword);
        
        // Set new password and activate account
        user.setPassword(passwordEncoder.encode(newPassword));
        user.setVerificationToken(null);
        user.setTokenExpiry(null);
        user.setFirstTimeLogin(false);
        user.setActive(true);
        user.setPasswordLastChangedAt(LocalDateTime.now());
        user.setLastLoginAt(LocalDateTime.now());
        userRepo.save(user);
        
        // Send confirmation email
        emailService.sendPasswordResetConfirmation(email, email);
        
        logAudit(user.getTenantId(), user.getId(), "ACCOUNT_ACTIVATED", "User", user.getId(), 
                Map.of("email", email));
        
        return Map.of(
                "message", "Password set successfully. Your account is now active.",
                "email", email
        );
    }

    /**
     * Handle failed login attempts and account locking
     */
    private void handleFailedLogin(User user) {
        int attempts = user.getFailedLoginAttempts() + 1;
        user.setFailedLoginAttempts(attempts);
        
        if (attempts >= MAX_FAILED_ATTEMPTS) {
            user.setFailedLoginAttempts(0); // A fresh count once the lock expires
            user.setAccountLockedUntil(LocalDateTime.now().plusMinutes(ACCOUNT_LOCK_MINUTES));
            logAudit(user.getTenantId(), user.getId(), "ACCOUNT_LOCKED", "User", user.getId(), 
                    Map.of("reason", "Too many failed login attempts"));
        }
        
        userRepo.save(user);
    }

    /**
     * Validate password strength
     */
    private void validatePasswordStrength(String password) {
        if (password == null || password.length() < 8) {
            throw new IllegalArgumentException("Password must be at least 8 characters long");
        }
        
        boolean hasUpper = password.chars().anyMatch(Character::isUpperCase);
        boolean hasLower = password.chars().anyMatch(Character::isLowerCase);
        boolean hasDigit = password.chars().anyMatch(Character::isDigit);
        boolean hasSpecial = password.chars().anyMatch(ch -> "!@#$%^&*()_+-=[]{}|;:,.<>?".indexOf(ch) >= 0);
        
        if (!hasUpper || !hasLower || !hasDigit || !hasSpecial) {
            throw new IllegalArgumentException(
                "Password must contain at least one uppercase letter, one lowercase letter, one digit, and one special character"
            );
        }
    }

    // Existing methods continue...
    
    public Optional<User> getUserById(String tenantId, String id) {
        return userRepo.findByTenantIdAndId(tenantId, id);
    }

    public Optional<User> getUserByUsername(String username) {
        return userRepo.findByUsername(username);
    }

    public List<User> getAllUsers(String tenantId) {
        return userRepo.findAllByTenantId(tenantId);
    }

    public User updateUser(String tenantId, String actingUserId, String id, Set<UserRole> newRoles, Boolean isActive) {
        User user = userRepo.findByTenantIdAndId(tenantId, id)
                .orElseThrow(() -> new RuntimeException("User not found"));
        Set<UserRole> roles = newRoles != null ? newRoles : user.getRoles();
        boolean active = isActive != null ? isActive : user.isActive();
        if (roles.isEmpty()) {
            throw new IllegalArgumentException("A user needs at least one role");
        }
        if (active && user.isFirstTimeLogin()) {
            throw new IllegalArgumentException("This user has not finished setting up their account yet");
        }
        if (!active || !roles.contains(UserRole.TENANT_ADMIN)) {
            requireAnotherAdmin(tenantId, user);
        }

        Map<String, Object> oldValues = Map.of("roles", names(user.getRoles()), "isActive", user.isActive());
        user.setRoles(roles);
        user.setActive(active);
        User savedUser = userRepo.save(user);
        logAudit(tenantId, actingUserId, "UPDATE", "User", savedUser.getId(),
                Map.of("oldValues", oldValues,
                       "newValues", Map.of("roles", names(roles), "isActive", active)));
        return savedUser;
    }

    public void deleteUser(String tenantId, String actingUserId, String id) {
        User userToDelete = userRepo.findByTenantIdAndId(tenantId, id)
                .orElseThrow(() -> new RuntimeException("User not found"));
        if (id.equals(actingUserId)) {
            throw new IllegalArgumentException("You cannot delete your own account");
        }
        requireAnotherAdmin(tenantId, userToDelete);
        userRepo.delete(userToDelete);
        logAudit(tenantId, actingUserId, "DELETE", "User", id, Map.of("deletedUser", userToDelete.getUsername()));
    }

    /** A family must never be left without someone who can manage it. */
    private void requireAnotherAdmin(String tenantId, User user) {
        boolean isActiveAdmin = user.isActive() && user.getRoles().contains(UserRole.TENANT_ADMIN);
        if (!isActiveAdmin) {
            return;
        }
        boolean anotherAdmin = userRepo.findAllByTenantId(tenantId).stream()
                .anyMatch(u -> !u.getId().equals(user.getId())
                        && u.isActive() && u.getRoles().contains(UserRole.TENANT_ADMIN));
        if (!anotherAdmin) {
            throw new IllegalArgumentException("The family needs at least one active admin");
        }
    }

    private List<String> names(Set<UserRole> roles) {
        return roles.stream().map(Enum::name).sorted().toList();
    }

    // ========== OWN ACCOUNT ==========

    public User updateDisplayName(String tenantId, String userId, String displayName) {
        User user = userRepo.findByTenantIdAndId(tenantId, userId)
                .orElseThrow(() -> new RuntimeException("User not found"));
        if (displayName == null || displayName.isBlank() || displayName.length() > 100) {
            throw new IllegalArgumentException("Display name must be 1 to 100 characters");
        }
        user.setDisplayName(displayName.trim());
        User saved = userRepo.save(user);
        logAudit(tenantId, userId, "UPDATE", "User", userId, Map.of("displayName", saved.getDisplayName()));
        return saved;
    }

    public void changePassword(String tenantId, String userId, String currentPassword, String newPassword) {
        User user = userRepo.findByTenantIdAndId(tenantId, userId)
                .orElseThrow(() -> new RuntimeException("User not found"));
        if (currentPassword == null || !passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw new IllegalArgumentException("Current password is incorrect");
        }
        validatePasswordStrength(newPassword);
        if (passwordEncoder.matches(newPassword, user.getPassword())) {
            throw new IllegalArgumentException("Choose a password you are not already using");
        }
        user.setPassword(passwordEncoder.encode(newPassword));
        user.setPasswordLastChangedAt(LocalDateTime.now());
        userRepo.save(user);
        logAudit(tenantId, userId, "CHANGE_PASSWORD", "User", userId, Map.of());
    }

    // ========== LOGIN BOOKKEEPING ==========

    private boolean isLocked(User user) {
        return user.getAccountLockedUntil() != null
                && user.getAccountLockedUntil().isAfter(LocalDateTime.now());
    }

    public void recordSuccessfulLogin(String username) {
        userRepo.findByUsername(username).ifPresent(user -> {
            user.setFailedLoginAttempts(0);
            user.setLastLoginAt(LocalDateTime.now());
            userRepo.save(user);
        });
    }

    public void recordFailedLogin(String username) {
        userRepo.findByUsername(username)
                .filter(user -> user.isActive() && !isLocked(user))
                .ifPresent(this::handleFailedLogin);
    }
}
