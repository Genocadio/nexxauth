package com.nexxserve.nexxauth;

import com.nexxserve.nexxauth.TestTenants.Backend;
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

import java.util.List;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A client calls only the services it was given, and only SERVER clients can be given any. */
@SpringBootTest
@AutoConfigureMockMvc
class ClientServicesIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void aNewServerClientGetsEverythingButPayments() throws Exception {
        Tenant tenant = TestTenants.create(mockMvc, objectMapper, "svc-defaults");
        JsonNode created = createClient(tenant, Map.of("name", "Backend", "type", "SERVER"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.services.length()").value(3))
                .andExpect(jsonPath("$.services[?(@ == 'PAYMENTS')]").isEmpty())
                .andReturn().getResponse().getContentAsString().transform(objectMapper::readTree);
        Backend backend = new Backend(created.get("clientKey").asString(), created.get("token").asString());

        mockMvc.perform(backend.sign(get(tenant.orgPath() + "/users"))).andExpect(status().isOk());
        mockMvc.perform(backend.sign(get(tenant.orgPath() + "/notifications"))).andExpect(status().isOk());
        mockMvc.perform(backend.sign(get(tenant.orgPath() + "/payments"))).andExpect(status().isForbidden());
    }

    @Test
    void appsAndWebPagesCannotBeGivenServices() throws Exception {
        Tenant tenant = TestTenants.create(mockMvc, objectMapper, "svc-apps");
        createClient(tenant, Map.of("name", "Web", "type", "WEB", "services", List.of("PAYMENTS")))
                .andExpect(status().isBadRequest());
        createClient(tenant, Map.of("name", "Phone", "type", "IOS", "requireAuthentication", true,
                "services", List.of("USERS")))
                .andExpect(status().isBadRequest());
        createClient(tenant, Map.of("name", "Phone", "type", "ANDROID", "requireAuthentication", true))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.services.length()").value(0));
    }

    @Test
    void changingServicesTakesEffectOnTheNextCall() throws Exception {
        Tenant tenant = TestTenants.create(mockMvc, objectMapper, "svc-update");
        Backend backend = TestTenants.backend(mockMvc, objectMapper, tenant);
        mockMvc.perform(backend.sign(get(tenant.orgPath() + "/payments"))).andExpect(status().isOk());

        updateServices(tenant, backend, List.of("USERS")).andExpect(status().isOk())
                .andExpect(jsonPath("$.services[0]").value("USERS"));

        mockMvc.perform(backend.sign(get(tenant.orgPath() + "/payments"))).andExpect(status().isForbidden());
        mockMvc.perform(backend.sign(get(tenant.orgPath() + "/webhooks/deliveries")))
                .andExpect(status().isForbidden());
        mockMvc.perform(backend.sign(get(tenant.orgPath() + "/users"))).andExpect(status().isOk());

        updateServices(tenant, backend, List.of()).andExpect(status().isOk());
        mockMvc.perform(backend.sign(get(tenant.orgPath() + "/users"))).andExpect(status().isForbidden());
    }

    @Test
    void theConsoleCanListWhatEachTypeMayDo() throws Exception {
        Tenant tenant = TestTenants.create(mockMvc, objectMapper, "svc-types");
        mockMvc.perform(get("/" + tenant.slug() + "/client-types").header("Authorization", "Bearer " + tenant.boss()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.type == 'SERVER')].allowedServices.length()").value(4))
                .andExpect(jsonPath("$[?(@.type == 'WEB')].allowedServices.length()").value(0));
    }

    private ResultActions createClient(Tenant tenant, Map<String, Object> body) throws Exception {
        return mockMvc.perform(post(tenant.orgPath() + "/clients")
                .header("Authorization", "Bearer " + tenant.boss())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private ResultActions updateServices(Tenant tenant, Backend backend, List<String> services) throws Exception {
        return mockMvc.perform(patch(tenant.orgPath() + "/clients/" + backend.clientKey())
                .header("Authorization", "Bearer " + tenant.boss())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("services", services))));
    }
}
