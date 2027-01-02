package in.shvms.famt_be;

import in.shvms.famt_be.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * The standard-user activation journey has to run for a user who has no token
 * yet: they are created inactive, receive a PIN by email, and only obtain
 * credentials at the end of the flow. The Bruno collection in {@code api/bruno}
 * marks every one of these requests {@code auth: none} for that reason.
 *
 * <p>If any of them sits behind {@code anyRequest().authenticated()}, Spring
 * Security rejects it with an empty 403 before the controller is reached, and
 * the account can never be activated. These tests assert the requests arrive at
 * the controller - they are expected to fail on business grounds (no such
 * user), which is what a populated {@code error} body proves.
 */
@AutoConfigureMockMvc
class AuthEndpointAccessIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    /**
     * Asserts the endpoint is publicly routable: not an empty 403 from the
     * security filter chain, but a real controller response.
     */
    private void assertReachableWithoutToken(String path, String json) throws Exception {
        MvcResult result = mockMvc.perform(post(path)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andReturn();

        int status = result.getResponse().getStatus();
        String body = result.getResponse().getContentAsString();

        assertThat(status)
                .as("%s must not be blocked by the security filter chain; "
                        + "a user activating their account has no token yet", path)
                .isNotEqualTo(403);
        assertThat(body)
                .as("%s should return a controller error body, not an empty security rejection", path)
                .contains("error");
    }

    @Test
    @DisplayName("POST /api/auth/first-login is reachable without a token")
    void firstLoginIsPublic() throws Exception {
        assertReachableWithoutToken("/api/auth/first-login",
                "{\"email\":\"nobody@example.com\",\"pin\":\"123456\"}");
    }

    @Test
    @DisplayName("POST /api/auth/verify-otp is reachable without a token")
    void verifyOtpIsPublic() throws Exception {
        assertReachableWithoutToken("/api/auth/verify-otp",
                "{\"email\":\"nobody@example.com\",\"otp\":\"123456\"}");
    }

    @Test
    @DisplayName("POST /api/auth/resend-otp is reachable without a token")
    void resendOtpIsPublic() throws Exception {
        assertReachableWithoutToken("/api/auth/resend-otp",
                "{\"email\":\"nobody@example.com\"}");
    }

    @Test
    @DisplayName("POST /api/auth/set-password is reachable without a token")
    void setPasswordIsPublic() throws Exception {
        assertReachableWithoutToken("/api/auth/set-password",
                "{\"email\":\"nobody@example.com\",\"newPassword\":\"MySecure123!Password\"}");
    }

    @Test
    @DisplayName("Tenant-scoped endpoints still require a token")
    void businessEndpointsStayProtected() throws Exception {
        // Guards against over-opening the filter chain while fixing the above.
        mockMvc.perform(post("/api/v1/tenants/any-tenant/people")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"Mallory\",\"gender\":\"OTHER\"}"))
                .andExpect(result -> assertThat(result.getResponse().getStatus())
                        .as("people endpoints must remain authenticated")
                        .isEqualTo(403));
    }
}
