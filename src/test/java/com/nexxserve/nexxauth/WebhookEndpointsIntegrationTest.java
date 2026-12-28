package com.nexxserve.nexxauth;

import com.nexxserve.nexxauth.TestTenants.Backend;
import com.nexxserve.nexxauth.TestTenants.Tenant;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.WebhookDelivery;
import com.nexxserve.nexxauth.entity.WebhookStatus;
import com.nexxserve.nexxauth.repository.OrganisationRepository;
import com.nexxserve.nexxauth.repository.WebhookDeliveryRepository;
import com.nexxserve.nexxauth.entity.WebhookEndpoint;
import com.nexxserve.nexxauth.repository.WebhookEndpointRepository;
import com.nexxserve.nexxauth.service.notify.NexxnotifyClient;
import com.nexxserve.nexxauth.service.webhook.WebhookDispatcher;
import com.nexxserve.nexxauth.service.webhook.WebhookOutbox;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Several webhook endpoints per organisation: each event goes only to the
 * endpoints subscribed to its group, a turned-off or removed endpoint gets
 * nothing more, and only the console can change where events go.
 */
@SpringBootTest
@AutoConfigureMockMvc
class WebhookEndpointsIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private OrganisationRepository organisations;
    @Autowired
    private WebhookDeliveryRepository deliveries;
    @Autowired
    private WebhookOutbox outbox;
    @Autowired
    private WebhookDispatcher dispatcher;
    @Autowired
    private WebhookEndpointRepository endpoints;
    @MockitoBean
    private NexxnotifyClient nexxnotify;

    @Test
    void anEndpointThatKeepsFailingIsTurnedOffAndItsSuperUsersAreTold() throws Exception {
        when(nexxnotify.isConfigured()).thenReturn(true);
        Tenant tenant = TestTenants.create(mockMvc, objectMapper, "wh-failing");
        Organisation organisation = organisations.findById(tenant.orgId()).orElseThrow();
        // Never reachable: tenant endpoints are only reached at public addresses.
        WebhookEndpoint endpoint = TestTenants.endpoint(endpoints, organisation, "http://127.0.0.1:9/hook");

        // A first failure starts the clock; the endpoint stays on.
        outbox.testEvent(organisation);
        dispatcher.dispatch(Instant.now());
        WebhookEndpoint failing = endpoints.findById(endpoint.getId()).orElseThrow();
        assertThat(failing.isEnabled()).isTrue();
        assertThat(failing.getFailingSince()).isNotNull();

        // Still failing past the grace period: turned off, and its waiting deliveries end.
        failing.setFailingSince(Instant.now().minus(Duration.ofDays(4)));
        endpoints.save(failing);
        WebhookDelivery next = outbox.testEvent(organisation).getFirst();
        WebhookDelivery waiting = outbox.testEvent(organisation).getFirst();
        waiting.setNextAttemptAt(Instant.now().plus(Duration.ofHours(1)));
        deliveries.save(waiting);
        dispatcher.dispatch(Instant.now());

        WebhookEndpoint off = endpoints.findById(endpoint.getId()).orElseThrow();
        assertThat(off.isEnabled()).isFalse();
        assertThat(off.getDisabledReason()).startsWith("Turned off automatically");
        // The attempt that tipped it over was waiting to retry: it ends too.
        assertThat(deliveries.findById(next.getId()).orElseThrow().getStatus()).isEqualTo(WebhookStatus.FAILED);
        assertThat(deliveries.findById(waiting.getId()).orElseThrow().getLastError())
                .isEqualTo("Endpoint was turned off automatically");
        verify(nexxnotify).sendNoticeToPlatformUser(anyString(), eq("webhook endpoint turned off"),
                contains("Test receiver"));

        // Turned back on by hand: the reason goes and the clock restarts.
        mockMvc.perform(patch(tenant.orgPath() + "/webhooks/endpoints/" + endpoint.getId())
                        .header("Authorization", "Bearer " + tenant.boss())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("enabled", true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.disabledReason").doesNotExist())
                .andExpect(jsonPath("$.failingSince").doesNotExist());
    }

    @Test
    void eventBodiesCarryTheirVersionAndTheCatalogListsEveryEvent() throws Exception {
        Tenant tenant = TestTenants.create(mockMvc, objectMapper, "wh-catalog");
        Organisation organisation = organisations.findById(tenant.orgId()).orElseThrow();
        TestTenants.endpoint(endpoints, organisation, "https://93.184.216.34/hooks");
        WebhookDelivery test = outbox.testEvent(organisation).getFirst();
        assertThat(objectMapper.readTree(test.getPayload()).get("version").asInt()).isEqualTo(1);

        mockMvc.perform(get(tenant.orgPath() + "/webhooks/events").header("Authorization", "Bearer " + tenant.boss()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.events[?(@.event == 'PAYMENT_SUCCEEDED')].group").value("PAYMENTS"))
                .andExpect(jsonPath("$.events[?(@.event == 'USER_STEP_REQUIRED')].data[3].name").value("level"));
    }

    @Test
    void eachEventGoesOnlyWhereItIsSubscribed() throws Exception {
        Tenant tenant = TestTenants.create(mockMvc, objectMapper, "wh-endpoints");
        Backend backend = TestTenants.backend(mockMvc, objectMapper, tenant);
        String own = "/" + tenant.slug() + "/organisations/webhooks";
        long users = add(tenant, "Auth service", "https://93.184.216.34/users", List.of("USERS", "STEPS"));
        long payments = add(tenant, "Billing", "https://93.184.216.35/payments", List.of("PAYMENTS"));

        // The organisation's backend reads them but cannot redirect events.
        mockMvc.perform(backend.sign(get(own + "/endpoints")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.endpoints.length()").value(2))
                .andExpect(jsonPath("$.endpoints[0].name").value("Auth service"));
        mockMvc.perform(backend.sign(post(own + "/endpoints")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("url", "https://93.184.216.36/x", "groups", List.of("PAYMENTS"))))))
                .andExpect(status().isForbidden());

        Organisation organisation = organisations.findById(tenant.orgId()).orElseThrow();
        outbox.paymentEvent(organisation, 42L, "PAYMENT_SUCCEEDED", "SUCCEEDED", Map.of("paymentId", 42));
        List<WebhookDelivery> paid = forEvent(tenant, "PAYMENT_SUCCEEDED");
        assertThat(paid).hasSize(1);
        assertThat(paid.getFirst().getEndpoint().getId()).isEqualTo(payments);

        // A test goes to every endpoint that is on, with one event id.
        List<WebhookDelivery> tests = outbox.testEvent(organisation);
        assertThat(tests).hasSize(2);
        assertThat(tests.get(0).getEventId()).isEqualTo(tests.get(1).getEventId());
        long toUsers = tests.stream().filter(d -> d.getEndpoint().getId() == users).findFirst().orElseThrow().getId();

        mockMvc.perform(get(tenant.orgPath() + "/webhooks/deliveries?endpointId=" + payments)
                        .header("Authorization", "Bearer " + tenant.boss()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].receiver").value("Billing"))
                .andExpect(jsonPath("$.content[0].endpointId").value(payments));

        // Turned off: its pending deliveries end, and nothing new is queued for it.
        update(tenant, users, Map.of("enabled", false)).andExpect(status().isOk());
        WebhookDelivery ended = deliveries.findById(toUsers).orElseThrow();
        assertThat(ended.getStatus()).isEqualTo(WebhookStatus.FAILED);
        assertThat(ended.getLastError()).isEqualTo("Endpoint was turned off");
        redeliver(tenant, toUsers).andExpect(status().isConflict());
        assertThat(outbox.testEvent(organisation)).hasSize(1);
        update(tenant, users, Map.of("enabled", true)).andExpect(status().isOk());
        redeliver(tenant, toUsers).andExpect(status().isAccepted());

        // Removed: its history stays, marked as such, and cannot be sent again.
        mockMvc.perform(delete(tenant.orgPath() + "/webhooks/endpoints/" + payments)
                        .header("Authorization", "Bearer " + tenant.boss()))
                .andExpect(status().isNoContent());
        long paidId = paid.getFirst().getId();
        mockMvc.perform(get(tenant.orgPath() + "/webhooks/deliveries/" + paidId)
                        .header("Authorization", "Bearer " + tenant.boss()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.receiver").value("Removed endpoint"))
                .andExpect(jsonPath("$.endpointId").doesNotExist());
        WebhookDelivery finished = deliveries.findById(paidId).orElseThrow();
        finished.setStatus(WebhookStatus.FAILED);
        deliveries.save(finished);
        redeliver(tenant, paidId).andExpect(status().isConflict());
    }

    private long add(Tenant tenant, String name, String url, List<String> groups) throws Exception {
        String body = mockMvc.perform(post(tenant.orgPath() + "/webhooks/endpoints")
                        .header("Authorization", "Bearer " + tenant.boss())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", name, "url", url, "groups", groups))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("id").asLong();
    }

    private ResultActions update(Tenant tenant, long id, Map<String, Object> body) throws Exception {
        return mockMvc.perform(patch(tenant.orgPath() + "/webhooks/endpoints/" + id)
                .header("Authorization", "Bearer " + tenant.boss())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(body)));
    }

    private ResultActions redeliver(Tenant tenant, long deliveryId) throws Exception {
        MockHttpServletRequestBuilder request = post(tenant.orgPath() + "/webhooks/deliveries/" + deliveryId
                + "/redeliver").header("Authorization", "Bearer " + tenant.boss());
        return mockMvc.perform(request);
    }

    private List<WebhookDelivery> forEvent(Tenant tenant, String event) {
        return deliveries.findByOrganisationIdOrderByCreatedAtDesc(tenant.orgId(), PageRequest.of(0, 50)).stream()
                .filter(d -> d.getEvent().equals(event))
                .toList();
    }

    private String json(Object body) {
        return objectMapper.writeValueAsString(body);
    }
}
