package in.shvms.famt_be;

import in.shvms.famt_be.config.JwtUtil;
import in.shvms.famt_be.entity.User;
import in.shvms.famt_be.entity.UserRole;
import in.shvms.famt_be.repositories.mongo.UserRepository;
import in.shvms.famt_be.service.CustomUserDetailsService;
import in.shvms.famt_be.service.EmailService;
import in.shvms.famt_be.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * {@code POST /api/auth/create-standard-user} saves the user and sends the PIN
 * email before it builds its response, so a failure while masking the password
 * surfaces as a 500 for an operation that actually succeeded - the admin sees an
 * error, the user still gets a PIN. {@code User.password} is Lombok
 * {@code @NonNull}, so assigning null to it throws.
 */
@AutoConfigureMockMvc
class CreateStandardUserEndpointIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository userRepo;
    @Autowired
    private JwtUtil jwtUtil;
    @Autowired
    private CustomUserDetailsService userDetailsService;
    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoSpyBean
    private EmailService emailService;

    private static final String TENANT = "tenant-create-std";
    private static final String ADMIN = "admin-create-std@example.com";

    private String adminToken;

    @BeforeEach
    void setUp() {
        userRepo.deleteAll();
        doNothing().when(emailService).sendWelcomeEmail(anyString(), anyString(), anyString());

        User admin = new User();
        admin.setTenantId(TENANT);
        admin.setUsername(ADMIN);
        admin.setPassword(passwordEncoder.encode("AdminPass123!"));
        admin.setRoles(Set.of(UserRole.TENANT_ADMIN));
        admin.setActive(true);
        admin.setEmailVerified(true);
        admin.setFirstTimeLogin(false);
        userRepo.save(admin);

        adminToken = jwtUtil.generateToken(userDetailsService.loadUserByUsername(ADMIN));
    }

    @Test
    @DisplayName("Creating a standard user returns 201, not a 500 from password masking")
    void createStandardUserReturnsCreated() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/create-standard-user")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"newbie@example.com\",\"displayName\":\"New Bie\"}"))
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertThat(result.getResponse().getStatus())
                .as("create-standard-user should report the success it actually achieved; body was: %s", body)
                .isEqualTo(201);

        assertThat(body)
                .as("the BCrypt hash must never reach the response")
                .doesNotContain("$2a$")
                .contains("newbie@example.com");

        assertThat(userRepo.findByUsername("newbie@example.com"))
                .as("the user should be persisted")
                .isPresent();
    }

    @Test
    @DisplayName("The persisted user is inactive and flagged for first-time login")
    void createdUserStartsInactive() throws Exception {
        mockMvc.perform(post("/api/auth/create-standard-user")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"pending@example.com\",\"displayName\":\"Pending Person\"}"))
                .andReturn();

        User created = userRepo.findByUsername("pending@example.com").orElseThrow();
        assertThat(created.isFirstTimeLogin()).isTrue();
        assertThat(created.isEmailVerified()).isFalse();
        assertThat(created.getPassword())
                .as("the stored password is the hashed PIN, never the PIN itself")
                .startsWith("$2a$");
    }
}
