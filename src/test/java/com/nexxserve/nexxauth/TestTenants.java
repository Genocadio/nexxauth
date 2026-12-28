package com.nexxserve.nexxauth;

import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Sets tenants up over the API for integration tests: a platform, its owner and one organisation. */
final class TestTenants {

    /** A platform {@code slug}, its owner's access token and its organisation {@code <slug>-org}. */
    record Tenant(String slug, String boss, long orgId) {

        String orgPath() {
            return "/" + slug + "/organisations/" + orgId;
        }
    }

    /** A SERVER client's id and token: how a tenant's backend calls the API. */
    record Backend(String clientKey, String token) {

        MockHttpServletRequestBuilder sign(MockHttpServletRequestBuilder request) {
            return request.header("X-Client-Id", clientKey).header("Authorization", "Bearer " + token);
        }
    }

    private TestTenants() {
    }

    static Tenant create(MockMvc mockMvc, ObjectMapper objectMapper, String slug) throws Exception {
        String boss = PlatformSignup.accessToken(objectMapper, PlatformSignup.register(mockMvc, objectMapper, Map.of(
                        "firstName", "F", "lastName", "L", "email", slug + "@nexx.io", "password", "password1",
                        "platformName", "Platform " + slug, "platformSlug", slug))
                .andExpect(status().isCreated()).andReturn());
        JsonNode organisation = json(objectMapper, mockMvc.perform(post("/" + slug + "/organisations")
                .header("Authorization", "Bearer " + boss)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("name", slug, "slug", slug + "-org"))))
                .andExpect(status().isCreated()));
        return new Tenant(slug, boss, organisation.get("id").asLong());
    }

    /** A client of the tenant's organisation, created by its owner; {@code type} WEB, SERVER, ... */
    static JsonNode client(MockMvc mockMvc, ObjectMapper objectMapper, Tenant tenant, String type) throws Exception {
        return json(objectMapper, mockMvc.perform(post(tenant.orgPath() + "/clients")
                .header("Authorization", "Bearer " + tenant.boss())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString("SERVER".equals(type)
                        ? Map.of("name", "Backend", "type", type, "requireAuthentication", true,
                                "services", List.of("USERS", "PAYMENTS", "NOTIFICATIONS", "WEBHOOKS"))
                        : Map.of("name", type + " client", "type", type))))
                .andExpect(status().isCreated()));
    }

    static Backend backend(MockMvc mockMvc, ObjectMapper objectMapper, Tenant tenant) throws Exception {
        JsonNode client = client(mockMvc, objectMapper, tenant, "SERVER");
        return new Backend(client.get("clientKey").asString(), client.get("token").asString());
    }

    /** Saves an endpoint for every event group, straight to the repository (no URL checks). */
    static com.nexxserve.nexxauth.entity.WebhookEndpoint endpoint(
            com.nexxserve.nexxauth.repository.WebhookEndpointRepository endpoints,
            com.nexxserve.nexxauth.entity.Organisation organisation, String url) {
        var endpoint = new com.nexxserve.nexxauth.entity.WebhookEndpoint();
        endpoint.setOrganisation(organisation);
        endpoint.setName("Test receiver");
        endpoint.setUrl(url);
        endpoint.setGroups(java.util.EnumSet.allOf(com.nexxserve.nexxauth.entity.WebhookEventGroup.class));
        return endpoints.save(endpoint);
    }

    private static JsonNode json(ObjectMapper objectMapper, ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
