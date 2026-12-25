package com.nexxserve.nexxauth;

import com.nexxserve.nexxauth.TestTenants.Tenant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Sessions are listed a page at a time: active ones first, then the most recently opened. */
@SpringBootTest
@AutoConfigureMockMvc
class OrganisationSessionListIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void sessionsArePagedActiveFirstAndFilteredInTheDatabase() throws Exception {
        Tenant tenant = TestTenants.create(mockMvc, objectMapper, "sl-page");
        String clientKey = TestTenants.client(mockMvc, objectMapper, tenant, "WEB").get("clientKey").asString();
        long ann = createUser(tenant, "ann");
        createUser(tenant, "ben");

        String first = signIn(tenant, clientKey, "ann", "laptop").sessionId();
        String second = signIn(tenant, clientKey, "ann", "phone").sessionId();
        String newest = signIn(tenant, clientKey, "ben", "tablet").sessionId();
        mockMvc.perform(delete(tenant.orgPath() + "/sessions/" + newest)
                        .header("Authorization", "Bearer " + tenant.boss()))
                .andExpect(status().isNoContent());

        // the revoked session is the newest, yet it comes last
        list(tenant, Map.of("size", "2"))
                .andExpect(jsonPath("$.content[*].sessionId", contains(second, first)))
                .andExpect(jsonPath("$.content[0].active").value(true))
                .andExpect(jsonPath("$.page.totalElements").value(3))
                .andExpect(jsonPath("$.page.totalPages").value(2));
        list(tenant, Map.of("size", "2", "page", "1"))
                .andExpect(jsonPath("$.content[*].sessionId", contains(newest)))
                .andExpect(jsonPath("$.content[0].active").value(false));

        list(tenant, Map.of("userId", String.valueOf(ann)))
                .andExpect(jsonPath("$.page.totalElements").value(2));
        list(tenant, Map.of("clientKey", clientKey))
                .andExpect(jsonPath("$.page.totalElements").value(3));
        mockMvc.perform(get(tenant.orgPath() + "/sessions/summary")
                        .header("Authorization", "Bearer " + tenant.boss()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.active").value(2))
                .andExpect(jsonPath("$.users").value(2));
        mockMvc.perform(get(tenant.orgPath() + "/sessions/summary").param("userId", String.valueOf(ann))
                        .header("Authorization", "Bearer " + tenant.boss()))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.users").value(1));
        list(tenant, Map.of("clientKey", "__none__"))
                .andExpect(jsonPath("$.content.length()").value(0))
                .andExpect(jsonPath("$.page.totalElements").value(0));
    }

    @Test
    void aMemberWithoutUserReadSeesOnlyTheirOwnSessions() throws Exception {
        Tenant tenant = TestTenants.create(mockMvc, objectMapper, "sl-own");
        String clientKey = TestTenants.client(mockMvc, objectMapper, tenant, "WEB").get("clientKey").asString();
        long cat = createUser(tenant, "cat");
        long dan = createUser(tenant, "dan");
        SignedIn own = signIn(tenant, clientKey, "cat", "laptop");
        String other = signIn(tenant, clientKey, "dan", "phone").sessionId();
        String asCat = "Bearer " + own.accessToken();
        String sessions = tenant.orgPath() + "/sessions";

        // no filter: narrowed to the caller, never everyone's
        mockMvc.perform(get(sessions).header("Authorization", asCat))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].sessionId", contains(own.sessionId())))
                .andExpect(jsonPath("$.content[0].userId").value((int) cat));
        mockMvc.perform(get(sessions).param("userId", String.valueOf(cat)).header("Authorization", asCat))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1));
        mockMvc.perform(get(sessions + "/summary").header("Authorization", asCat))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.users").value(1));
        mockMvc.perform(get(sessions + "/" + own.sessionId() + "/timeline").header("Authorization", asCat))
                .andExpect(status().isOk());

        // someone else's: refused, and their session's timeline does not exist for this caller
        mockMvc.perform(get(sessions).param("userId", String.valueOf(dan)).header("Authorization", asCat))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(sessions + "/summary").param("userId", String.valueOf(dan))
                        .header("Authorization", asCat))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(sessions + "/" + other + "/timeline").header("Authorization", asCat))
                .andExpect(status().isNotFound());

        // the platform owner still sees both
        list(tenant, Map.of()).andExpect(jsonPath("$.page.totalElements").value(2));
    }

    private ResultActions list(Tenant tenant, Map<String, String> params) throws Exception {
        var request = get(tenant.orgPath() + "/sessions").header("Authorization", "Bearer " + tenant.boss());
        params.forEach(request::param);
        return mockMvc.perform(request).andExpect(status().isOk());
    }

    private long createUser(Tenant tenant, String username) throws Exception {
        String json = mockMvc.perform(post(tenant.orgPath() + "/users")
                        .header("Authorization", "Bearer " + tenant.boss())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "firstName", username, "username", username, "password", "passw0rd-sess"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json).get("id").asLong();
    }

    /** A sign-in: the session it opened and its access token. */
    private record SignedIn(String sessionId, String accessToken) {
    }

    /** Signs in from a distinct device, so each call opens its own session. */
    private SignedIn signIn(Tenant tenant, String clientKey, String username, String device) throws Exception {
        Set<String> before = sessionIds(tenant);
        String json = mockMvc.perform(post("/" + tenant.slug() + "/auth/login")
                        .header("X-Client-Id", clientKey)
                        .header("User-Agent", "test-" + device)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("organisationId", tenant.orgId(),
                                "identifier", username, "identifierType", "USERNAME",
                                "password", "passw0rd-sess"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTHENTICATED"))
                .andExpect(jsonPath("$.actionToken").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        Set<String> after = sessionIds(tenant);
        after.removeAll(before);
        assertThat(after).hasSize(1);
        return new SignedIn(after.iterator().next(), objectMapper.readTree(json).get("accessToken").asString());
    }

    private Set<String> sessionIds(Tenant tenant) throws Exception {
        JsonNode page = objectMapper.readTree(list(tenant, Map.of("size", "100"))
                .andReturn().getResponse().getContentAsString());
        Set<String> ids = new HashSet<>();
        page.get("content").forEach(session -> ids.add(session.get("sessionId").asString()));
        return ids;
    }
}
