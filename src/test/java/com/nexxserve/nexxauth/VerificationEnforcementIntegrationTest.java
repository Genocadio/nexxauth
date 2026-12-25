package com.nexxserve.nexxauth;

import com.nexxserve.nexxauth.TestTenants.Tenant;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.repository.OrganisationUserRepository;
import com.nexxserve.nexxauth.service.notify.NexxnotifyClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Turning email verification on "for existing users" flags, in bulk, exactly the
 * live accounts with an unverified email, and signs them out; turning it off
 * clears the flag again. Verified, already-flagged and deleted accounts are left alone.
 */
@SpringBootTest
@AutoConfigureMockMvc
class VerificationEnforcementIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private OrganisationUserRepository users;
    @Autowired
    private TransactionTemplate transactions;

    @MockitoBean
    private NexxnotifyClient nexxnotifyClient;

    @BeforeEach
    void notificationsAreWired() {
        when(nexxnotifyClient.isConfigured()).thenReturn(true);
        when(nexxnotifyClient.isAvailable()).thenReturn(true);
    }

    @Test
    void enforcingAndClearingTouchOnlyTheAccountsItShould() throws Exception {
        Tenant tenant = TestTenants.create(mockMvc, objectMapper, "ve-bulk");
        String clientKey = TestTenants.client(mockMvc, objectMapper, tenant, "WEB").get("clientKey").asString();
        long unverified = createUser(tenant, Map.of("username", "unverified", "email", "u@ve.io"));
        long verified = createUser(tenant, Map.of("username", "verified", "email", "v@ve.io"));
        long flagged = createUser(tenant, Map.of("username", "flagged", "email", "f@ve.io"));
        long deleted = createUser(tenant, Map.of("username", "deleted", "email", "d@ve.io"));
        long phoneOnly = createUser(tenant, Map.of("username", "phoneonly", "phone", "+250788000222"));
        change(verified, user -> user.getEmails().iterator().next().setVerifiedAt(Instant.now()));
        change(flagged, user -> user.setRequireEmailVerificationAtNextLogin(true));
        change(deleted, user -> user.setDeletedAt(Instant.now()));
        signIn(tenant, clientKey, "unverified");
        String hashBefore = users.findById(unverified).orElseThrow().getDataHash();

        authConfig(tenant, Map.of("emailVerificationEnabled", true, "enforceEmailVerificationForExistingUsers", true));

        assertThat(emailRequired(unverified)).isTrue();
        assertThat(emailRequired(verified)).isFalse();
        assertThat(emailRequired(flagged)).isTrue();
        assertThat(emailRequired(deleted)).isFalse();
        assertThat(emailRequired(phoneOnly)).isFalse();
        assertThat(users.findById(unverified).orElseThrow().getDataHash()).isNotEqualTo(hashBefore);
        sessionSummary(tenant, unverified).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.active").value(0));

        change(deleted, user -> user.setRequireEmailVerificationAtNextLogin(true));
        authConfig(tenant, Map.of("emailVerificationEnabled", false));

        assertThat(emailRequired(unverified)).isFalse();
        assertThat(emailRequired(flagged)).isFalse();
        assertThat(emailRequired(deleted)).isTrue(); // deleted accounts are not touched
    }

    private boolean emailRequired(long userId) {
        return users.findById(userId).orElseThrow().isRequireEmailVerificationAtNextLogin();
    }

    private void authConfig(Tenant tenant, Map<String, Object> body) throws Exception {
        mockMvc.perform(patch(tenant.orgPath() + "/auth-config")
                        .header("Authorization", "Bearer " + tenant.boss())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk());
    }

    private ResultActions sessionSummary(Tenant tenant, long userId)
            throws Exception {
        return mockMvc.perform(get(tenant.orgPath() + "/sessions/summary").param("userId", String.valueOf(userId))
                        .header("Authorization", "Bearer " + tenant.boss()))
                .andExpect(status().isOk());
    }

    private void signIn(Tenant tenant, String clientKey, String username) throws Exception {
        mockMvc.perform(post("/" + tenant.slug() + "/auth/login")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("organisationId", tenant.orgId(),
                                "identifier", username, "identifierType", "USERNAME",
                                "password", "passw0rd-enforce"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTHENTICATED"));
    }

    private long createUser(Tenant tenant, Map<String, String> fields) throws Exception {
        Map<String, Object> body = new HashMap<>(fields);
        body.put("firstName", fields.get("username"));
        body.put("password", "passw0rd-enforce");
        String json = mockMvc.perform(post(tenant.orgPath() + "/users")
                        .header("Authorization", "Bearer " + tenant.boss())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json).get("id").asLong();
    }

    private void change(long userId, Consumer<OrganisationUser> edit) {
        transactions.executeWithoutResult(tx -> {
            OrganisationUser user = users.findById(userId).orElseThrow();
            edit.accept(user);
            users.save(user);
        });
    }
}
