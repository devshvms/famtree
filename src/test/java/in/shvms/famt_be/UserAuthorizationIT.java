package in.shvms.famt_be;

import in.shvms.famt_be.config.JwtUtil;
import in.shvms.famt_be.entity.User;
import in.shvms.famt_be.entity.UserRole;
import in.shvms.famt_be.entity.UserStatus;
import in.shvms.famt_be.repositories.mongo.UserRepository;
import in.shvms.famt_be.service.CustomUserDetailsService;
import in.shvms.famt_be.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/**
 * The holes this controller used to have, each pinned shut.
 *
 * <p>Every one of these was reproduced against a running instance before the
 * fix: a MEMBER promoted themselves to ADMIN with their own token and the
 * change took effect on their next login; the tenant listing returned every
 * user's BCrypt hash to anyone who asked; and the tenant came from the URL, so
 * one tenant could read and edit another's accounts.
 */
@AutoConfigureMockMvc
class UserAuthorizationIT extends AbstractIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepo;
    @Autowired private JwtUtil jwtUtil;
    @Autowired private CustomUserDetailsService userDetailsService;
    @Autowired private PasswordEncoder passwordEncoder;

    private static final String TENANT_A = "tenant-authz-a";
    private static final String TENANT_B = "tenant-authz-b";

    private String adminAToken;
    private String memberAToken;
    private String adminBToken;
    private String memberAId;

    private User persist(String tenantId, String username, UserRole role) {
        User user = new User();
        user.setTenantId(tenantId);
        user.setUsername(username);
        user.setPassword(passwordEncoder.encode("Passw0rd!Strong"));
        user.setRole(role);
        user.setStatus(UserStatus.ACTIVE);
        return userRepo.save(user);
    }

    private String tokenFor(String username) {
        return jwtUtil.generateToken(userDetailsService.loadUserByUsername(username));
    }

    @BeforeEach
    void setUp() {
        userRepo.deleteAll();
        persist(TENANT_A, "admin-a@example.com", UserRole.ADMIN);
        User memberA = persist(TENANT_A, "member-a@example.com", UserRole.MEMBER);
        persist(TENANT_B, "admin-b@example.com", UserRole.ADMIN);

        memberAId = memberA.getId();
        adminAToken = tokenFor("admin-a@example.com");
        memberAToken = tokenFor("member-a@example.com");
        adminBToken = tokenFor("admin-b@example.com");
    }

    @Test
    @DisplayName("A member cannot promote themselves to admin")
    void memberCannotSelfPromote() throws Exception {
        mockMvc.perform(put("/api/v1/users/tenants/{t}/{id}", TENANT_A, memberAId)
                        .header("Authorization", "Bearer " + memberAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"ADMIN\"}"))
                .andExpect(r -> assertThat(r.getResponse().getStatus()).isEqualTo(403));

        assertThat(userRepo.findById(memberAId).orElseThrow().getRole())
                .as("the role must be unchanged in the database, not merely refused in the response")
                .isEqualTo(UserRole.MEMBER);
    }

    @Test
    @DisplayName("A member cannot list the tenant's users")
    void memberCannotListUsers() throws Exception {
        mockMvc.perform(get("/api/v1/users/tenants/{t}", TENANT_A)
                        .header("Authorization", "Bearer " + memberAToken))
                .andExpect(r -> assertThat(r.getResponse().getStatus()).isEqualTo(403));
    }

    @Test
    @DisplayName("A member cannot delete another account")
    void memberCannotDelete() throws Exception {
        mockMvc.perform(delete("/api/v1/users/tenants/{t}/{id}", TENANT_A, memberAId)
                        .header("Authorization", "Bearer " + memberAToken))
                .andExpect(r -> assertThat(r.getResponse().getStatus()).isEqualTo(403));

        assertThat(userRepo.findById(memberAId)).isPresent();
    }

    @Test
    @DisplayName("An admin of one tenant cannot reach another tenant's users")
    void adminCannotCrossTenants() throws Exception {
        mockMvc.perform(get("/api/v1/users/tenants/{t}", TENANT_A)
                        .header("Authorization", "Bearer " + adminBToken))
                .andExpect(r -> assertThat(r.getResponse().getStatus())
                        .as("the {tenantId} path variable is not a credential")
                        .isEqualTo(403));

        mockMvc.perform(put("/api/v1/users/tenants/{t}/{id}", TENANT_A, memberAId)
                        .header("Authorization", "Bearer " + adminBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"ADMIN\"}"))
                .andExpect(r -> assertThat(r.getResponse().getStatus()).isEqualTo(403));

        assertThat(userRepo.findById(memberAId).orElseThrow().getRole()).isEqualTo(UserRole.MEMBER);
    }

    @Test
    @DisplayName("No user response ever carries a password hash or token")
    void responsesNeverLeakCredentials() throws Exception {
        MvcResult list = mockMvc.perform(get("/api/v1/users/tenants/{t}", TENANT_A)
                        .header("Authorization", "Bearer " + adminAToken))
                .andReturn();
        assertThat(list.getResponse().getStatus()).isEqualTo(200);

        MvcResult one = mockMvc.perform(get("/api/v1/users/tenants/{t}/{id}", TENANT_A, memberAId)
                        .header("Authorization", "Bearer " + adminAToken))
                .andReturn();
        MvcResult me = mockMvc.perform(get("/api/v1/users/me")
                        .header("Authorization", "Bearer " + memberAToken))
                .andReturn();

        for (MvcResult result : new MvcResult[]{list, one, me}) {
            String body = result.getResponse().getContentAsString();
            assertThat(body)
                    .as("a BCrypt hash must never appear in a response body")
                    .doesNotContain("$2a$")
                    .doesNotContain("$2b$");
            assertThat(body).doesNotContain("\"password\"");
            assertThat(body).doesNotContain("verificationToken");
        }
        assertThat(one.getResponse().getContentAsString()).contains("member-a@example.com");
    }

    @Test
    @DisplayName("An admin may still administer their own tenant")
    void adminRetainsControl() throws Exception {
        mockMvc.perform(put("/api/v1/users/tenants/{t}/{id}", TENANT_A, memberAId)
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"ADMIN\"}"))
                .andExpect(r -> assertThat(r.getResponse().getStatus()).isEqualTo(200));

        assertThat(userRepo.findById(memberAId).orElseThrow().getRole()).isEqualTo(UserRole.ADMIN);
    }

    @Test
    @DisplayName("The tenant's last admin cannot be demoted or deleted")
    void lastAdminIsProtected() throws Exception {
        String adminAId = userRepo.findByUsername("admin-a@example.com").orElseThrow().getId();

        mockMvc.perform(put("/api/v1/users/tenants/{t}/{id}", TENANT_A, adminAId)
                        .header("Authorization", "Bearer " + adminAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"MEMBER\"}"))
                .andExpect(r -> assertThat(r.getResponse().getStatus()).isEqualTo(400));

        mockMvc.perform(delete("/api/v1/users/tenants/{t}/{id}", TENANT_A, adminAId)
                        .header("Authorization", "Bearer " + adminAToken))
                .andExpect(r -> assertThat(r.getResponse().getStatus()).isEqualTo(400));

        assertThat(userRepo.findById(adminAId).orElseThrow().getRole()).isEqualTo(UserRole.ADMIN);
    }

    @Test
    @DisplayName("The retired register and authenticate endpoints are gone")
    void removedEndpointsAreGone() throws Exception {
        // POST /register took its role set from the request body.
        mockMvc.perform(post("/api/v1/users/register")
                        .header("Authorization", "Bearer " + memberAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"mallory@example.com\",\"password\":\"Passw0rd!Strong\","
                                + "\"tenantId\":\"" + TENANT_B + "\",\"roles\":[\"ADMIN\"]}"))
                .andExpect(r -> assertThat(r.getResponse().getStatus()).isIn(403, 404, 405));

        assertThat(userRepo.findByUsername("mallory@example.com"))
                .as("no account may be created through the retired endpoint")
                .isEmpty();

        mockMvc.perform(post("/api/v1/users/authenticate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin-a@example.com\",\"password\":\"Passw0rd!Strong\"}"))
                .andExpect(r -> assertThat(r.getResponse().getStatus()).isIn(403, 404, 405));
    }

    @Test
    @DisplayName("A second admin cannot register into an occupied tenant")
    void tenantTakeoverIsRefused() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/register-admin")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"usurper@example.com\",\"password\":\"Passw0rd!Strong\","
                                + "\"tenantId\":\"" + TENANT_A + "\"}"))
                .andReturn();

        assertThat(result.getResponse().getStatus())
                .as("register-admin is public, so it must refuse a tenant that already has an "
                        + "admin - and a refusal is a 409, not a 500")
                .isEqualTo(409);
        assertThat(userRepo.findByUsername("usurper@example.com")).isEmpty();
    }
}
