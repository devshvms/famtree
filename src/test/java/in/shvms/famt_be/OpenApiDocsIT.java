package in.shvms.famt_be;

import in.shvms.famt_be.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * springdoc has to match the Spring generation it runs on. 2.2.0 targets Boot
 * 3.1/3.2 and threw {@code NoSuchMethodError:
 * ControllerAdviceBean.<init>(Object)} on Boot 3.4, because Spring 6.2 removed
 * that constructor - so {@code /v3/api-docs} answered 500 and Swagger UI was
 * dead while still being advertised in the README. Nothing caught it, because
 * no test ever asked the app to describe itself.
 */
@AutoConfigureMockMvc
class OpenApiDocsIT extends AbstractIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("/v3/api-docs serves a usable spec, publicly")
    void apiDocsAreServed() throws Exception {
        MvcResult result = mockMvc.perform(get("/v3/api-docs")).andReturn();

        assertThat(result.getResponse().getStatus())
                .as("api-docs must not 500; a springdoc/Spring version mismatch is the usual cause")
                .isEqualTo(200);

        String body = result.getResponse().getContentAsString();
        assertThat(body).contains("\"openapi\"");

        // A spec that parses but describes nothing is just as broken.
        assertThat(body)
                .as("every controller group should appear in the spec")
                .contains("/api/auth/login")
                .contains("/api/v1/locations")
                .contains("/api/v1/tenants/{tenantId}/people")
                .contains("/api/v1/tenants/{tenantId}/events")
                .contains("/api/v1/tenants/{tenantId}/lineages");
    }
}
