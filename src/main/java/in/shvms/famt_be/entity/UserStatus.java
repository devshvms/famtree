package in.shvms.famt_be.entity;

/**
 * Where an account sits in the activation journey.
 *
 * <p>This replaces three overlapping booleans - {@code isActive},
 * {@code emailVerified} and {@code firstTimeLogin} - whose eight combinations
 * encoded only three meaningful states, and whose disagreement was what let
 * {@code set-password} be reached out of order.
 */
public enum UserStatus {

    /** Invited. The emailed PIN is the only credential; first-login consumes it. */
    PENDING_PIN,

    /** OTP verified. The account is waiting for its owner to choose a password. */
    PENDING_PASSWORD,

    /** Fully activated; logs in with a password like anyone else. */
    ACTIVE;

    /** Only an ACTIVE account may authenticate with a password. */
    public boolean canLogIn() {
        return this == ACTIVE;
    }
}
