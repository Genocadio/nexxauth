package com.nexxserve.nexxauth;

import com.nexxserve.nexxauth.entity.NotificationDelivery;
import com.nexxserve.nexxauth.entity.NotificationFailureCode;
import com.nexxserve.nexxauth.entity.NotificationStatus;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationDelivery;
import com.nexxserve.nexxauth.entity.VerificationPurpose;
import com.nexxserve.nexxauth.entity.WebhookDelivery;
import com.nexxserve.nexxauth.repository.NotificationDeliveryRepository;
import com.nexxserve.nexxauth.repository.OrganisationRepository;
import com.nexxserve.nexxauth.repository.WebhookDeliveryRepository;
import com.nexxserve.nexxauth.service.notify.DeliveryReport;
import com.nexxserve.nexxauth.service.notify.NexxnotifyClient;
import com.nexxserve.nexxauth.service.notify.NotificationDeliveryService;
import com.nexxserve.nexxauth.service.notify.NotificationSendException;
import com.nexxserve.nexxauth.service.notify.NotificationStatusChecker;
import com.nexxserve.nexxauth.service.notify.SendReceipt;
import com.nexxserve.nexxauth.service.notify.StatusCallbackVerifier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Delivery reports: pushed by nexxnotify (signed), or found by polling when a
 * push is lost. Each changes only the tenant's own record, once.
 */
@SpringBootTest
@AutoConfigureMockMvc
class NotificationDeliveryStatusIntegrationTest {

    private static final byte[] SECRET = "test-callback-secret".getBytes(StandardCharsets.UTF_8);
    private static final String CALLBACK = "/integrations/nexxnotify/delivery-status";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private OrganisationRepository organisations;

    @Autowired
    private com.nexxserve.nexxauth.repository.WebhookEndpointRepository webhookEndpoints;
    @Autowired
    private NotificationDeliveryService deliveryService;
    @Autowired
    private NotificationDeliveryRepository deliveries;
    @Autowired
    private WebhookDeliveryRepository webhooks;
    @Autowired
    private NotificationStatusChecker checker;
    @MockitoBean
    private NexxnotifyClient nexxnotify;

    private record Tenant(String slug, String boss, Organisation organisation) {
    }

    @Test
    void aSignedReportSettlesTheNotificationOnceAndTellsTheTenant() throws Exception {
        Tenant tenant = tenant("ds-push");
        NotificationDelivery sent = send(tenant, "send-push-1", VerificationChannel.SMS);
        assertThat(sent.getNextCheckAt()).isNotNull();

        callback(Map.of("type", "send.status", "send_id", "send-push-1", "tenant_id", tenantId(tenant),
                "channel", "sms", "status", "delivered")).andExpect(status().isNoContent());
        String path = "/" + tenant.slug() + "/organisations/" + tenantId(tenant) + "/notifications/" + sent.getId();
        mockMvc.perform(get(path).header("Authorization", "Bearer " + tenant.boss()))
                .andExpect(jsonPath("$.status").value("DELIVERED"))
                .andExpect(jsonPath("$.completedAt").exists());

        // A late or repeated report never changes a final status.
        callback(Map.of("send_id", "send-push-1", "tenant_id", tenantId(tenant), "channel", "sms",
                "status", "failed", "error_code", "blocked")).andExpect(status().isNoContent());
        NotificationDelivery settled = deliveries.findById(sent.getId()).orElseThrow();
        assertThat(settled.getStatus()).isEqualTo(NotificationStatus.DELIVERED);
        assertThat(settled.getNextCheckAt()).isNull();

        assertThat(webhooks.findByOrganisationIdOrderByCreatedAtDesc(tenant.organisation().getId(), PageRequest.of(0, 10)))
                .extracting(WebhookDelivery::getEvent).containsExactly("NOTIFICATION_DELIVERED");
    }

    @Test
    void reportsThatAreUnsignedStaleMalformedOrForAnotherTenantChangeNothing() throws Exception {
        Tenant tenant = tenant("ds-guard");
        Tenant other = tenant("ds-guard-other");
        NotificationDelivery sent = send(tenant, "send-guard-1", VerificationChannel.EMAIL);
        byte[] body = objectMapper.writeValueAsBytes(Map.of("send_id", "send-guard-1",
                "tenant_id", tenantId(tenant), "status", "delivered"));
        String now = String.valueOf(Instant.now().getEpochSecond());
        String stale = String.valueOf(Instant.now().minus(Duration.ofMinutes(10)).getEpochSecond());

        signed(body, now, "v1=00").andExpect(status().isUnauthorized());
        signed(body, stale, StatusCallbackVerifier.sign(SECRET, stale, body)).andExpect(status().isUnauthorized());
        mockMvc.perform(post(CALLBACK).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        byte[] junk = "not json".getBytes(StandardCharsets.UTF_8);
        signed(junk, now, StatusCallbackVerifier.sign(SECRET, now, junk)).andExpect(status().isBadRequest());
        // Authentic, but naming another tenant or channel: acknowledged and ignored.
        callback(Map.of("send_id", "send-guard-1", "tenant_id", tenantId(other), "status", "delivered"))
                .andExpect(status().isNoContent());
        callback(Map.of("send_id", "send-guard-1", "tenant_id", tenantId(tenant), "channel", "sms",
                "status", "delivered")).andExpect(status().isNoContent());
        callback(Map.of("send_id", "no-such-send", "tenant_id", tenantId(tenant), "status", "delivered"))
                .andExpect(status().isNoContent());

        assertThat(deliveries.findById(sent.getId()).orElseThrow().getStatus()).isEqualTo(NotificationStatus.SENT);
    }

    @Test
    void pollingCatchesLostReportsAndStopsWhenThereIsNothingToLearn() throws Exception {
        Tenant tenant = tenant("ds-poll");
        NotificationDelivery failing = send(tenant, "send-poll-1", VerificationChannel.SMS);
        NotificationDelivery unknown = send(tenant, "send-poll-2", VerificationChannel.SMS);
        NotificationDelivery unreachable = send(tenant, "send-poll-3", VerificationChannel.EMAIL);
        when(nexxnotify.sendStatus(eq("send-poll-1"), eq(VerificationChannel.SMS))).thenReturn(Optional.of(
                new DeliveryReport(NotificationStatus.FAILED, NotificationFailureCode.EXPIRED)));
        when(nexxnotify.sendStatus(eq("send-poll-2"), eq(VerificationChannel.SMS))).thenReturn(Optional.empty());
        when(nexxnotify.sendStatus(eq("send-poll-3"), eq(VerificationChannel.EMAIL))).thenThrow(
                new NotificationSendException(NotificationFailureCode.SERVICE_UNAVAILABLE, "down"));

        Instant later = Instant.now().plus(Duration.ofMinutes(2));
        checker.checkDue(later);

        NotificationDelivery failed = deliveries.findById(failing.getId()).orElseThrow();
        assertThat(failed.getStatus()).isEqualTo(NotificationStatus.FAILED);
        assertThat(failed.getFailureCode()).isEqualTo(NotificationFailureCode.EXPIRED);
        assertThat(deliveries.findById(unknown.getId()).orElseThrow().getNextCheckAt()).isNull();
        NotificationDelivery retried = deliveries.findById(unreachable.getId()).orElseThrow();
        assertThat(retried.getCheckAttempts()).isEqualTo(1);
        assertThat(retried.getNextCheckAt()).isAfter(later);

        // Past the tracking window, SENT is the last word.
        checker.checkDue(Instant.now().plus(Duration.ofHours(23).plusMinutes(59)));
        assertThat(deliveries.findById(unreachable.getId()).orElseThrow().getNextCheckAt()).isNull();
        assertThat(deliveries.findById(unreachable.getId()).orElseThrow().getStatus())
                .isEqualTo(NotificationStatus.SENT);
    }

    private NotificationDelivery send(Tenant tenant, String sendId, VerificationChannel channel) {
        deliveryService.recordSent(new NotificationDeliveryService.Send(tenant.organisation(),
                        VerificationPurpose.PASSWORD_RESET, channel, VerificationDelivery.OTP,
                        channel == VerificationChannel.SMS ? "+250788000001" : "user@example.com"),
                new SendReceipt(sendId, NotificationStatus.SENT));
        return deliveries.findFirstBySendId(sendId).orElseThrow();
    }

    private ResultActions callback(Map<String, String> payload) throws Exception {
        byte[] body = objectMapper.writeValueAsBytes(payload);
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        return signed(body, timestamp, StatusCallbackVerifier.sign(SECRET, timestamp, body));
    }

    private ResultActions signed(byte[] body, String timestamp, String signature) throws Exception {
        return mockMvc.perform(post(CALLBACK).contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Nexxnotify-Timestamp", timestamp).header("X-Nexxnotify-Signature", signature));
    }

    private static String tenantId(Tenant tenant) {
        return String.valueOf(tenant.organisation().getId());
    }

    /** A platform with one organisation that has its own (public) webhook receiver. */
    private Tenant tenant(String slug) throws Exception {
        TestTenants.Tenant created = TestTenants.create(mockMvc, objectMapper, slug);
        Organisation organisation = organisations.findById(created.orgId()).orElseThrow();
        TestTenants.endpoint(webhookEndpoints, organisation, "https://93.184.216.34/hooks");
        return new Tenant(slug, created.boss(), organisation);
    }
}
