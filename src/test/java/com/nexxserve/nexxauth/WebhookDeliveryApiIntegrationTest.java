package com.nexxserve.nexxauth;

import com.nexxserve.nexxauth.TestTenants.Backend;
import com.nexxserve.nexxauth.TestTenants.Tenant;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.WebhookDelivery;
import com.nexxserve.nexxauth.entity.WebhookStatus;
import com.nexxserve.nexxauth.repository.OrganisationRepository;
import com.nexxserve.nexxauth.repository.WebhookDeliveryRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A tenant's view of its webhooks: list, read, redeliver and test; never another tenant's. */
@SpringBootTest
@AutoConfigureMockMvc
class WebhookDeliveryApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private OrganisationRepository organisations;

    @Autowired
    private com.nexxserve.nexxauth.repository.WebhookEndpointRepository webhookEndpoints;
    @Autowired
    private WebhookDeliveryRepository deliveries;

    @Test
    void aTenantReadsRedeliversAndTestsOnlyItsOwnWebhooks() throws Exception {
        Tenant tenant = TestTenants.create(mockMvc, objectMapper, "wh-api");
        Tenant other = TestTenants.create(mockMvc, objectMapper, "wh-api-other");
        Backend backend = TestTenants.backend(mockMvc, objectMapper, tenant);
        String own = "/" + tenant.slug() + "/organisations/webhooks";

        // No receiver yet: a test event has nowhere to go.
        asBackend(post(own + "/test"), backend).andExpect(status().isConflict());
        Organisation organisation = organisations.findById(tenant.orgId()).orElseThrow();
        TestTenants.endpoint(webhookEndpoints, organisation, "https://93.184.216.34/hooks");
        long id = objectMapper.readTree(asBackend(post(own + "/test"), backend)
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.event").value("WEBHOOK_TEST"))
                .andReturn().getResponse().getContentAsString()).get("id").asLong();
        WebhookDelivery delivery = deliveries.findById(id).orElseThrow();

        mockMvc.perform(get(tenant.orgPath() + "/webhooks/deliveries")
                        .header("Authorization", "Bearer " + tenant.boss()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(id))
                .andExpect(jsonPath("$.content[0].payload").doesNotExist());
        asBackend(get(own + "/deliveries/" + id), backend)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload").value(delivery.getPayload()));

        // Only a finished delivery can be sent again, with a fresh set of attempts.
        asBackend(post(own + "/deliveries/" + id + "/redeliver"), backend).andExpect(status().isConflict());
        delivery.setStatus(WebhookStatus.DELIVERED);
        delivery.setAttempts(1);
        deliveries.save(delivery);
        asBackend(post(own + "/deliveries/" + id + "/redeliver"), backend)
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.attempts").value(0));

        // Test events are rate limited per organisation: 5 at once, two used above.
        for (int i = 0; i < 3; i++) {
            asBackend(post(own + "/test"), backend).andExpect(status().isAccepted());
        }
        asBackend(post(own + "/test"), backend)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));

        // Another tenant sees none of it.
        mockMvc.perform(get(tenant.orgPath() + "/webhooks/deliveries")
                        .header("Authorization", "Bearer " + other.boss()))
                .andExpect(status().isForbidden());
        asBackend(get("/" + other.slug() + "/organisations/webhooks/deliveries/" + id),
                TestTenants.backend(mockMvc, objectMapper, other)).andExpect(status().isNotFound());
    }

    private ResultActions asBackend(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request, Backend backend)
            throws Exception {
        return mockMvc.perform(backend.sign(request));
    }
}
