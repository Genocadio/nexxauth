package com.nexxserve.nexxauth;

import com.nexxserve.nexxauth.TestTenants.Backend;
import com.nexxserve.nexxauth.TestTenants.Tenant;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogEntry;
import com.nexxserve.nexxauth.repository.LogEntryRepository;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Client settings are checked when saved, shown as they really apply, and every change is audited. */
@SpringBootTest
@AutoConfigureMockMvc
class ClientSettingsIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private LogEntryRepository logEntries;

    @Test
    void networkListsAreCheckedAndTidiedWhenSaved() throws Exception {
        Tenant tenant = TestTenants.create(mockMvc, objectMapper, "cs-network");
        Backend backend = TestTenants.backend(mockMvc, objectMapper, tenant);

        update(tenant, backend, Map.of("ipAllowlist", "10.0.0.0/8, 1.2.3.4\n2001:db8::/32",
                "deniedCountries", "rw, ke, T1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ipAllowlist").value("10.0.0.0/8,1.2.3.4,2001:db8:0:0:0:0:0:0/32"))
                .andExpect(jsonPath("$.deniedCountries").value("RW,KE,T1"));

        update(tenant, backend, Map.of("ipDenylist", "10.0.0.0/33")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("10.0.0.0/33")));
        update(tenant, backend, Map.of("ipAllowlist", "example.com")).andExpect(status().isBadRequest());
        update(tenant, backend, Map.of("allowedCountries", "Rwanda")).andExpect(status().isBadRequest());
        createClient(tenant, Map.of("name", "Bad", "type", "WEB", "ipDenylist", "300.1.1.1"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void theEffectiveViewSaysWhereEachValueComesFrom() throws Exception {
        Tenant tenant = TestTenants.create(mockMvc, objectMapper, "cs-effective");
        Backend backend = TestTenants.backend(mockMvc, objectMapper, tenant);
        update(tenant, backend, Map.of("accessTokenTtlSeconds", 600)).andExpect(status().isOk());

        mockMvc.perform(get(clientPath(tenant, backend) + "/effective")
                        .header("Authorization", "Bearer " + tenant.boss()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessTokenTtlSeconds.value").value(600))
                .andExpect(jsonPath("$.accessTokenTtlSeconds.source").value("CLIENT"))
                .andExpect(jsonPath("$.refreshTokenTtlSeconds.source").value("ORGANISATION"))
                .andExpect(jsonPath("$.maxSessionsPerUser.source").value("ORGANISATION"))
                .andExpect(jsonPath("$.services.length()").value(4));

        // a client never reads client configuration, not even its own
        mockMvc.perform(backend.sign(get(clientPath(tenant, backend) + "/effective")))
                .andExpect(status().isForbidden());
    }

    @Test
    void changesAreAuditedWithWhoAndWhat() throws Exception {
        Tenant tenant = TestTenants.create(mockMvc, objectMapper, "cs-audit");
        Backend backend = TestTenants.backend(mockMvc, objectMapper, tenant);

        update(tenant, backend, Map.of("services", List.of("USERS"), "ipAllowlist", "10.0.0.0/8"))
                .andExpect(status().isOk());
        update(tenant, backend, Map.of("maxSessionsPerUser", 3)).andExpect(status().isOk());

        Map<LogCategory, String> updates = logEntries.findAll().stream()
                .filter(entry -> AuthAuditService.ORG_CLIENT_UPDATED.equals(entry.getEventType()))
                .filter(entry -> "cs-audit@nexx.io".equals(entry.getActor()))
                .collect(Collectors.toMap(LogEntry::getCategory, LogEntry::getDetail));
        assertThat(updates).hasSize(2);
        assertThat(updates.get(LogCategory.SECURITY))
                .isEqualTo("Backend: services: [USERS, PAYMENTS, NOTIFICATIONS, WEBHOOKS] -> [USERS]; "
                        + "ipAllowlist: +10.0.0.0/8");
        assertThat(updates.get(LogCategory.CONFIG)).isEqualTo("Backend: maxSessionsPerUser: null -> 3");
    }

    @Test
    void anUpdateThatChangesNothingIsNotLogged() throws Exception {
        Tenant tenant = TestTenants.create(mockMvc, objectMapper, "cs-noop");
        Backend backend = TestTenants.backend(mockMvc, objectMapper, tenant);

        update(tenant, backend, Map.of("enabled", true)).andExpect(status().isOk());

        assertThat(logEntries.findAll().stream()
                .filter(entry -> AuthAuditService.ORG_CLIENT_UPDATED.equals(entry.getEventType()))
                .filter(entry -> "cs-noop@nexx.io".equals(entry.getActor()))).isEmpty();
    }

    private ResultActions update(Tenant tenant, Backend backend, Map<String, Object> body) throws Exception {
        return mockMvc.perform(patch(clientPath(tenant, backend))
                .header("Authorization", "Bearer " + tenant.boss())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private ResultActions createClient(Tenant tenant, Map<String, Object> body) throws Exception {
        return mockMvc.perform(post(tenant.orgPath() + "/clients")
                .header("Authorization", "Bearer " + tenant.boss())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)));
    }

    private static String clientPath(Tenant tenant, Backend backend) {
        return tenant.orgPath() + "/clients/" + backend.clientKey();
    }
}
