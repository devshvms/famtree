package in.shvms.famt_be.dto.requests;

import lombok.Data;

/**
 * Request to set a password at the end of the activation journey.
 *
 * <p>{@code passwordToken} is the single-use token that {@code verify-otp}
 * returns. Without it this endpoint trusted the email address alone, so once an
 * account had verified its OTP, anyone who knew the address could claim it.
 */
@Data
public class SetPasswordRequest {
    private String email;
    private String passwordToken;
    private String newPassword;
}
