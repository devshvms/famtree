package in.shvms.famt_be;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.shvms.famt_be.entity.Location;
import in.shvms.famt_be.entity.LocationType;
import in.shvms.famt_be.entity.User;
import in.shvms.famt_be.entity.UserRole;
import in.shvms.famt_be.repositories.mongo.UserRepository;
import in.shvms.famt_be.repositories.neo4j.LocationRepository;
import in.shvms.famt_be.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * Drives the HTTP API exactly as the web app does, from creating a family to
 * drawing its tree. The response shapes asserted here are the contract the
 * frontend is written against.
 */
@AutoConfigureMockMvc
class FamilyApiIT extends AbstractIntegrationTest {

    private static final String PASSWORD = "Correct-Horse-9";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository userRepo;
    @Autowired
    private LocationRepository locationRepo;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private final ObjectMapper json = new ObjectMapper();

    private String tenantId;
    private String adminEmail;
    private String admin;

    private record Response(int status, JsonNode body) {}

    private Response call(HttpMethod method, String path, String token, String body) throws Exception {
        var builder = request(method, path);
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        var response = mockMvc.perform(builder).andReturn().getResponse();
        return new Response(response.getStatus(), json.readTree(response.getContentAsString()));
    }

    private Response get(String path) throws Exception {
        return call(HttpMethod.GET, path, admin, null);
    }

    private Response post(String path, String body) throws Exception {
        return call(HttpMethod.POST, path, admin, body);
    }

    private String people() {
        return "/api/v1/tenants/" + tenantId + "/people";
    }

    private Response login(String email) throws Exception {
        return call(HttpMethod.POST, "/api/auth/login", null,
                "{\"username\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD));
    }

    private String createPerson(String name) throws Exception {
        Response response = post(people(), "{\"firstName\":\"%s\",\"gender\":\"OTHER\"}".formatted(name));
        assertThat(response.status()).as("%s", response.body()).isEqualTo(201);
        return response.body().get("id").asText();
    }

    private Response addRelative(String anchorId, String relation, String name, String extra) throws Exception {
        return post(people() + "/" + anchorId + "/relatives",
                "{\"relation\":\"%s\",\"person\":{\"firstName\":\"%s\",\"gender\":\"OTHER\"}%s}"
                        .formatted(relation, name, extra));
    }

    private String memberToken() throws Exception {
        String email = UUID.randomUUID() + "@example.com";
        User member = new User();
        member.setTenantId(tenantId);
        member.setUsername(email);
        member.setPassword(passwordEncoder.encode(PASSWORD));
        member.setRoles(Set.of(UserRole.STANDARD_USER));
        member.setActive(true);
        member.setEmailVerified(true);
        member.setFirstTimeLogin(false);
        userRepo.save(member);
        return login(email).body().get("token").asText();
    }

    @BeforeEach
    void registerFamily() throws Exception {
        tenantId = call(HttpMethod.POST, "/api/auth/tenants", null,
                "{\"name\":\"Family %s\"}".formatted(UUID.randomUUID())).body().get("id").asText();
        adminEmail = UUID.randomUUID() + "@example.com";
        Response registered = call(HttpMethod.POST, "/api/auth/register-admin", null,
                "{\"username\":\"%s\",\"password\":\"%s\",\"tenantId\":\"%s\"}"
                        .formatted(adminEmail, PASSWORD, tenantId));
        assertThat(registered.status()).as("%s", registered.body()).isEqualTo(201);
        admin = login(adminEmail).body().get("token").asText();
    }

    @Test
    void loginReturnsRolesAsPlainStrings() throws Exception {
        assertThat(login(adminEmail).body().get("roles").get(0).asText()).isEqualTo("ROLE_TENANT_ADMIN");
    }

    @Test
    void nobodyCanRegisterAsAdminOfAnExistingFamily() throws Exception {
        Response response = call(HttpMethod.POST, "/api/auth/register-admin", null,
                "{\"username\":\"intruder@example.com\",\"password\":\"%s\",\"tenantId\":\"%s\"}"
                        .formatted(PASSWORD, tenantId));
        assertThat(response.status()).isEqualTo(403);
        assertThat(userRepo.findByUsername("intruder@example.com")).isEmpty();
    }

    @Test
    void repeatedWrongPasswordsLockTheAccount() throws Exception {
        for (int i = 0; i < 5; i++) {
            assertThat(call(HttpMethod.POST, "/api/auth/login", null,
                    "{\"username\":\"%s\",\"password\":\"nope\"}".formatted(adminEmail)).status()).isEqualTo(401);
        }
        assertThat(login(adminEmail).status()).isEqualTo(423);
    }

    @Test
    void addsRelativesAndReturnsThemAsAGraph() throws Exception {
        String asha = createPerson("Asha");
        String ravi = addRelative(asha, "SPOUSE", "Ravi", "").body().get("id").asText();
        String mother = addRelative(asha, "PARENT", "Kamala", "").body().get("id").asText();
        String child = addRelative(asha, "CHILD", "Meera", ",\"otherParentId\":\"" + ravi + "\"")
                .body().get("id").asText();
        String brother = addRelative(asha, "SIBLING", "Arun", "").body().get("id").asText();

        JsonNode graph = get("/api/v1/tenants/" + tenantId + "/family-graph").body();

        assertThat(graph.get("people")).hasSize(5);
        assertThat(graph.get("spousalLinks")).as("one link per couple").hasSize(1);
        assertThat(graph.get("spousalLinks").get(0).get("status").asText()).isEqualTo("MARRIED");
        assertThat(graph.get("parentChildLinks"))
                .extracting(l -> l.get("parentId").asText() + ">" + l.get("childId").asText())
                .containsExactlyInAnyOrder(
                        mother + ">" + asha, mother + ">" + brother, asha + ">" + child, ravi + ">" + child);

        JsonNode detail = get(people() + "/" + asha).body();
        assertThat(detail.get("parents")).hasSize(1);
        assertThat(detail.get("children")).hasSize(1);
        assertThat(detail.get("spouses")).hasSize(1);
    }

    @Test
    void aRejectedRelationshipLeavesNoStrayPerson() throws Exception {
        String asha = createPerson("Asha");
        assertThat(addRelative(asha, "PARENT", "One", "").status()).isEqualTo(201);
        assertThat(addRelative(asha, "PARENT", "Two", "").status()).isEqualTo(201);

        assertThat(addRelative(asha, "PARENT", "Three", "").status()).isEqualTo(400);

        assertThat(get(people()).body()).hasSize(3);
    }

    @Test
    void nobodyCanBecomeTheirOwnAncestor() throws Exception {
        String grandparent = createPerson("Grandparent");
        String parent = addRelative(grandparent, "CHILD", "Parent", "").body().get("id").asText();
        String child = addRelative(parent, "CHILD", "Child", "").body().get("id").asText();

        Response loop = post(people() + "/relationships/parent-child",
                "{\"parentId\":\"%s\",\"childId\":\"%s\",\"relationshipType\":\"BIOLOGICAL\"}"
                        .formatted(child, grandparent));

        assertThat(loop.status()).isEqualTo(400);
    }

    @Test
    void updatingAPersonKeepsRelativesAndCanClearFields() throws Exception {
        String lineage = post("/api/v1/tenants/" + tenantId + "/lineages", "{\"name\":\"Main\"}")
                .body().get("id").asText();
        String asha = createPerson("Asha");
        addRelative(asha, "CHILD", "Meera", "");
        addRelative(asha, "SPOUSE", "Ravi", "");
        String path = people() + "/" + asha;

        JsonNode updated = call(HttpMethod.PUT, path, admin,
                "{\"firstName\":\"Asha\",\"gender\":\"FEMALE\",\"lineageId\":\"%s\",\"deceased\":true,\"biography\":\"Teacher\"}"
                        .formatted(lineage)).body();
        assertThat(updated.get("lineageId").asText()).isEqualTo(lineage);
        assertThat(updated.get("deceased").asBoolean()).isTrue();

        call(HttpMethod.PUT, path, admin, "{\"firstName\":\"Asha\",\"gender\":\"FEMALE\"}");
        JsonNode graph = get("/api/v1/tenants/" + tenantId + "/family-graph").body();
        JsonNode node = null;
        for (JsonNode p : graph.get("people")) {
            if (p.get("id").asText().equals(asha)) {
                node = p;
            }
        }
        assertThat(node).isNotNull();
        assertThat(node.get("lineageId").isNull()).isTrue();
        assertThat(node.get("deceased").asBoolean()).isFalse();
        assertThat(graph.get("parentChildLinks")).hasSize(1);
        assertThat(graph.get("spousalLinks")).hasSize(1);

        assertThat(call(HttpMethod.DELETE, path, admin, null).status()).isEqualTo(204);
        JsonNode after = get("/api/v1/tenants/" + tenantId + "/family-graph").body();
        assertThat(after.get("people")).as("deleting a person keeps their relatives").hasSize(2);
        assertThat(after.get("parentChildLinks")).isEmpty();
        assertThat(after.get("spousalLinks")).isEmpty();
    }

    @Test
    void spousalStatusCanChange() throws Exception {
        String asha = createPerson("Asha");
        String ravi = addRelative(asha, "SPOUSE", "Ravi", "").body().get("id").asText();

        assertThat(call(HttpMethod.PUT, people() + "/relationships/spousal", admin,
                "{\"person1Id\":\"%s\",\"person2Id\":\"%s\",\"status\":\"DIVORCED\"}".formatted(asha, ravi))
                .status()).isEqualTo(200);

        JsonNode links = get("/api/v1/tenants/" + tenantId + "/family-graph").body().get("spousalLinks");
        assertThat(links).hasSize(1);
        assertThat(links.get(0).get("status").asText()).isEqualTo("DIVORCED");
    }

    @Test
    void eventsWithMarriedParticipantsCanBeSavedUpdatedAndDeleted() throws Exception {
        String asha = createPerson("Asha");
        String ravi = addRelative(asha, "SPOUSE", "Ravi", "").body().get("id").asText();
        String events = "/api/v1/tenants/" + tenantId + "/events";

        Response created = post(events, "{\"eventType\":\"Wedding\",\"participantIds\":[\"%s\",\"%s\"]}"
                .formatted(asha, ravi));
        assertThat(created.status()).as("%s", created.body()).isEqualTo(201);
        String id = created.body().get("id").asText();

        Response updated = call(HttpMethod.PUT, events + "/" + id, admin,
                "{\"eventType\":\"Wedding\",\"participantIds\":[\"%s\"]}".formatted(asha));
        assertThat(updated.status()).as("%s", updated.body()).isEqualTo(200);
        assertThat(updated.body().get("participantIds")).hasSize(1);

        assertThat(call(HttpMethod.DELETE, events + "/" + id, admin, null).status()).isEqualTo(204);
        assertThat(get(people()).body()).as("deleting an event keeps the people").hasSize(2);
    }

    @Test
    void membersCannotManageUsersDeletePeopleOrReadTheAuditLog() throws Exception {
        String person = createPerson("Asha");
        String member = memberToken();

        assertThat(call(HttpMethod.GET, "/api/v1/users/tenants/" + tenantId, member, null).status()).isEqualTo(403);
        assertThat(call(HttpMethod.DELETE, people() + "/" + person, member, null).status()).isEqualTo(403);
        assertThat(call(HttpMethod.GET, "/api/v1/tenants/" + tenantId + "/audit-logs", member, null).status())
                .isEqualTo(403);
        assertThat(call(HttpMethod.GET, "/api/v1/tenants/" + tenantId + "/family-graph", member, null).status())
                .isEqualTo(200);
    }

    @Test
    void anotherFamilysDataIsOutOfReach() throws Exception {
        String mine = createPerson("Asha");
        String myTenant = tenantId;
        registerFamily(); // admin is now the admin of a different family

        for (String path : new String[]{
                "/api/v1/users/tenants/" + myTenant,
                "/api/v1/tenants/" + myTenant,
                "/api/v1/tenants/" + myTenant + "/family-graph",
                "/api/v1/tenants/" + myTenant + "/audit-logs",
                "/api/v1/tenants/" + myTenant + "/people"}) {
            assertThat(get(path).status()).as(path).isEqualTo(403);
        }

        // Creating "with" someone else's ID must create a new person, not overwrite theirs
        Response created = post(people(),
                "{\"id\":\"%s\",\"firstName\":\"Mallory\",\"gender\":\"OTHER\"}".formatted(mine));
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.body().get("id").asText()).isNotEqualTo(mine);
    }

    @Test
    void userResponsesNeverCarrySecrets() throws Exception {
        Response users = get("/api/v1/users/tenants/" + tenantId);
        assertThat(users.status()).isEqualTo(200);
        JsonNode user = users.body().get(0);
        assertThat(user.has("password")).isFalse();
        assertThat(user.has("verificationToken")).isFalse();
        assertThat(user.get("isActive").asBoolean()).isTrue();
    }

    @Test
    void theLastAdminCannotBeDemoted() throws Exception {
        String id = get("/api/v1/users/me").body().get("id").asText();
        assertThat(call(HttpMethod.PUT, "/api/v1/users/tenants/" + tenantId + "/" + id, admin,
                "{\"roles\":[\"STANDARD_USER\"]}").status()).isEqualTo(400);
    }

    @Test
    void passwordChangeNeedsTheCurrentPassword() throws Exception {
        String path = "/api/v1/users/me/password";
        assertThat(post(path, "{\"currentPassword\":\"wrong\",\"newPassword\":\"Another-Pass-7\"}").status())
                .isEqualTo(400);
        assertThat(post(path, "{\"currentPassword\":\"%s\",\"newPassword\":\"Another-Pass-7\"}".formatted(PASSWORD))
                .status()).isEqualTo(204);
        assertThat(login(adminEmail).status()).isEqualTo(401);
    }

    @Test
    void auditLogNamesTheActorAndFilters() throws Exception {
        createPerson("Asha");
        JsonNode page = get("/api/v1/tenants/" + tenantId + "/audit-logs?entityType=Person&action=CREATE").body();
        assertThat(page.get("total").asInt()).isEqualTo(1);
        assertThat(page.get("items").get(0).get("actor").asText()).isEqualTo(adminEmail);
        assertThat(page.get("items").get(0).get("timestamp").asText())
                .as("times must say which zone they are in").matches(".*(Z|[+-]\\d\\d:\\d\\d)$");
    }

    @Test
    void aPlaceComesWithItsParents() throws Exception {
        Location country = new Location();
        country.setId("country-family-api-it");
        country.setLocationName("Testland");
        country.setLocationType(LocationType.COUNTRY);
        locationRepo.save(country);
        String parent = country.getId();
        for (String type : new String[]{"STATE", "DISTRICT"}) {
            Response created = post("/api/v1/locations",
                    "{\"locationName\":\"Some %s\",\"locationType\":\"%s\",\"parentLocationId\":\"%s\"}"
                            .formatted(type.toLowerCase(), type, parent));
            assertThat(created.status()).as("%s", created.body()).isEqualTo(201);
            parent = created.body().get("id").asText();
        }

        JsonNode district = get("/api/v1/locations/" + parent).body();
        assertThat(district.at("/parentLocation/locationType").asText()).isEqualTo("STATE");
        assertThat(district.at("/parentLocation/parentLocation/locationName").asText()).isEqualTo("Testland");

        // And someone can live there
        String person = post(people(), "{\"firstName\":\"Asha\",\"gender\":\"FEMALE\",\"currentResidenceId\":\"%s\"}"
                .formatted(parent)).body().get("id").asText();
        assertThat(get(people() + "/" + person).body().at("/currentResidence/fullPath").asText())
                .contains("Testland");
    }

    @Test
    void familyCanBeRenamed() throws Exception {
        String path = "/api/v1/tenants/" + tenantId;
        assertThat(call(HttpMethod.PUT, path, admin, "{\"name\":\"Sharma Family\"}").status()).isEqualTo(200);
        assertThat(get(path).body().get("name").asText()).isEqualTo("Sharma Family");
        assertThat(call(HttpMethod.PUT, path, admin, "{\"name\":\" \"}").status()).isEqualTo(400);
    }
}
