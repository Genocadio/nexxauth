package com.nexxserve.nexxauth;

import io.micrometer.core.instrument.MeterRegistry;
import com.nexxserve.nexxauth.TestTenants.Tenant;
import com.nexxserve.nexxauth.entity.WebhookDelivery;
import com.nexxserve.nexxauth.entity.WebhookStatus;
import com.nexxserve.nexxauth.repository.OrganisationRepository;
import com.nexxserve.nexxauth.repository.WebhookDeliveryRepository;
import com.nexxserve.nexxauth.service.webhook.WebhookDispatcher;
import com.nexxserve.nexxauth.service.webhook.WebhookOutbox;
import com.nexxserve.nexxauth.util.Hashes;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Webhooks are queued with the change they report and sent by the dispatcher
 * to a real HTTP receiver: signed over the exact body, retried on failure,
 * given up after the last attempt.
 */
@SpringBootTest
@AutoConfigureMockMvc
class WebhookDispatcherIntegrationTest {

    private record Received(String body, String authorization, String webhookId) {
    }

    private static final List<Received> RECEIVED = new CopyOnWriteArrayList<>();
    private static final AtomicInteger ANSWER = new AtomicInteger(200);
    /** The receiver answers 500 for this organisation's events (0: none). */
    private static final java.util.concurrent.atomic.AtomicLong FAIL_FOR_ORG = new java.util.concurrent.atomic.AtomicLong();
    private static final HttpServer RECEIVER = startReceiver();

    @DynamicPropertySource
    static void sharedReceiver(DynamicPropertyRegistry registry) {
        registry.add("app.auth-webhooks.url",
                () -> "http://127.0.0.1:" + RECEIVER.getAddress().getPort() + "/hook");
    }

    /** Every test starts with a receiver that accepts everything. */
    @BeforeEach
    void resetReceiver() {
        ANSWER.set(200);
        FAIL_FOR_ORG.set(0);
        RECEIVED.clear();
    }

    @AfterAll
    static void stopReceiver() {
        RECEIVER.stop(0);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private WebhookDispatcher dispatcher;

    @Autowired
    private MeterRegistry meters;

    @Autowired
    private WebhookDeliveryRepository deliveries;

    @Autowired
    private WebhookOutbox outbox;

    @Autowired
    private OrganisationRepository organisations;

    @Autowired
    private com.nexxserve.nexxauth.repository.WebhookEndpointRepository webhookEndpoints;

    @Test
    void aSignInIsQueuedThenDeliveredSignedOverTheExactBody() throws Exception {
        long orgId = signUpUser("wh-sign", "signer");
        WebhookDelivery queued = latestFor(orgId);
        assertThat(queued.getEvent()).isEqualTo("USER_SIGNED_IN");
        assertThat(queued.getStatus()).isEqualTo(WebhookStatus.PENDING);

        ANSWER.set(200);
        RECEIVED.clear();
        dispatcher.dispatch(Instant.now());

        Received received = RECEIVED.stream().filter(r -> queued.getEventId().equals(r.webhookId()))
                .findFirst().orElseThrow();
        assertThat(received.body()).isEqualTo(queued.getPayload());
        JsonNode claims = claimsOf(received.authorization());
        assertThat(claims.get("type").asString()).isEqualTo("org-webhook");
        assertThat(claims.get("event").asString()).isEqualTo("USER_SIGNED_IN");
        assertThat(claims.get("eventId").asString()).isEqualTo(queued.getEventId());
        assertThat(claims.get("bodySha256").asString()).isEqualTo(Hashes.sha256Base64Url(received.body()));
        assertThat(objectMapper.readTree(received.body()).get("id").asString()).isEqualTo(queued.getEventId());
        assertThat(deliveries.findById(queued.getId()).orElseThrow().getStatus()).isEqualTo(WebhookStatus.DELIVERED);
    }

    @Test
    void aFailedAttemptIsRetriedLaterThenGivenUp() throws Exception {
        long orgId = signUpUser("wh-retry", "retrier");
        WebhookDelivery queued = latestFor(orgId);
        Instant now = Instant.now();
        double gaveUpBefore = gaveUpCount();

        ANSWER.set(500);
        dispatcher.dispatch(now);
        WebhookDelivery failedOnce = deliveries.findById(queued.getId()).orElseThrow();
        assertThat(failedOnce.getStatus()).isEqualTo(WebhookStatus.PENDING);
        assertThat(failedOnce.getAttempts()).isEqualTo(1);
        assertThat(failedOnce.getLastError()).isEqualTo("Receiver answered HTTP 500");
        assertThat(failedOnce.getNextAttemptAt()).isAfter(now.plusSeconds(29));

        for (int attempt = 2; attempt <= WebhookDispatcher.MAX_ATTEMPTS; attempt++) {
            now = now.plus(Duration.ofHours(13));
            dispatcher.dispatch(now);
        }
        WebhookDelivery gaveUp = deliveries.findById(queued.getId()).orElseThrow();
        assertThat(gaveUp.getStatus()).isEqualTo(WebhookStatus.FAILED);
        assertThat(gaveUp.getAttempts()).isEqualTo(WebhookDispatcher.MAX_ATTEMPTS);
        assertThat(gaveUp.getNextAttemptAt()).isNull();
        assertThat(gaveUpCount()).isGreaterThan(gaveUpBefore);
    }

    private double gaveUpCount() {
        var counter = meters.find("nexxauth.webhooks.attempts").tag("outcome", "gave_up").counter();
        return counter == null ? 0 : counter.count();
    }

    @Test
    void paymentEventsNeverGoToTheSharedReceiver() throws Exception {
        long orgId = signUpUser("wh-pay", "payer");
        long before = deliveries.count();
        outbox.paymentEvent(organisations.findById(orgId).orElseThrow(), 1L, "PAYMENT_SUCCEEDED", "SUCCEEDED",
                Map.of("paymentId", 1L));
        assertThat(deliveries.count()).isEqualTo(before);
    }

    @Test
    void aFailingReceiverOnlyHoldsUpItsOwnDeliveries() throws Exception {
        long slow = signUpUser("wh-slow", "slowpoke");
        long fine = signUpUser("wh-fine", "fine");
        WebhookDelivery first = latestFor(slow);
        WebhookDelivery second = deliveries.save(copyOf(first));
        WebhookDelivery other = latestFor(fine);

        FAIL_FOR_ORG.set(slow);
        try {
            dispatcher.dispatch(Instant.now());
        } finally {
            FAIL_FOR_ORG.set(0);
        }
        // One of the two was tried and failed; the other waits: its receiver just failed.
        assertThat(deliveries.findById(first.getId()).orElseThrow().getAttempts()
                + deliveries.findById(second.getId()).orElseThrow().getAttempts()).isEqualTo(1);
        assertThat(deliveries.findById(other.getId()).orElseThrow().getStatus()).isEqualTo(WebhookStatus.DELIVERED);
    }

    @Test
    void aTenantReceiverIsNeverReachedAtAnInternalAddress() throws Exception {
        long orgId = signUpUser("wh-internal", "internal");
        // As if its name had been rebound to an internal address after the URL was saved.
        var organisation = organisations.findById(orgId).orElseThrow();
        TestTenants.endpoint(webhookEndpoints, organisation,
                "http://127.0.0.1:" + RECEIVER.getAddress().getPort() + "/hook");
        deliveries.deleteAll(deliveries.findByOrganisationIdOrderByCreatedAtDesc(orgId, PageRequest.of(0, 50)));
        WebhookDelivery delivery = outbox.testEvent(organisation).getFirst();
        RECEIVED.clear();

        dispatcher.dispatch(Instant.now());

        WebhookDelivery tried = deliveries.findById(delivery.getId()).orElseThrow();
        assertThat(tried.getLastError()).isEqualTo("Receiver unreachable");
        assertThat(RECEIVED).isEmpty();
    }

    @Test
    void aStaleCopyCannotOverwriteANewerState() throws Exception {
        long orgId = signUpUser("wh-stale", "stale");
        WebhookDelivery fresh = latestFor(orgId);
        WebhookDelivery stale = deliveries.findById(fresh.getId()).orElseThrow();

        fresh.setStatus(WebhookStatus.DELIVERED);
        deliveries.save(fresh);
        stale.setAttempts(5);
        assertThatThrownBy(() -> deliveries.save(stale))
                .isInstanceOf(org.springframework.orm.ObjectOptimisticLockingFailureException.class);
        assertThat(deliveries.findById(fresh.getId()).orElseThrow().getStatus()).isEqualTo(WebhookStatus.DELIVERED);
    }

    private WebhookDelivery copyOf(WebhookDelivery source) {
        WebhookDelivery copy = new WebhookDelivery();
        copy.setOrganisation(source.getOrganisation());
        copy.setEventId(java.util.UUID.randomUUID().toString());
        copy.setEvent(source.getEvent());
        copy.setSubject(source.getSubject());
        copy.setReason(source.getReason());
        copy.setPayload(source.getPayload());
        copy.setSharedReceiverAllowed(true);
        copy.setStatus(WebhookStatus.PENDING);
        copy.setNextAttemptAt(source.getNextAttemptAt());
        return copy;
    }

    private WebhookDelivery latestFor(long orgId) {
        return deliveries.findByOrganisationIdOrderByCreatedAtDesc(orgId, PageRequest.of(0, 1)).getFirst();
    }

    /** A platform, an organisation and one user who signs up (and so signs in). */
    private long signUpUser(String slug, String username) throws Exception {
        Tenant tenant = TestTenants.create(mockMvc, objectMapper, slug);
        String clientKey = TestTenants.client(mockMvc, objectMapper, tenant, "WEB").get("clientKey").asString();
        mockMvc.perform(post("/" + slug + "/auth/register")
                        .header("X-Client-Id", clientKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("organisationId", tenant.orgId(),
                                "username", username, "email", username + "@example.com",
                                "password", "passw0rd1", "firstName", "U", "lastName", "S"))))
                .andExpect(status().isCreated());
        return tenant.orgId();
    }

    private JsonNode claimsOf(String authorization) {
        String token = authorization.substring("Bearer ".length());
        byte[] payload = Base64.getUrlDecoder().decode(token.split("\\.")[1]);
        return objectMapper.readTree(new String(payload, StandardCharsets.UTF_8));
    }

    private static HttpServer startReceiver() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/hook", exchange -> {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                RECEIVED.add(new Received(body, exchange.getRequestHeaders().getFirst("Authorization"),
                        exchange.getRequestHeaders().getFirst("X-Webhook-Id")));
                long failing = FAIL_FOR_ORG.get();
                boolean fail = failing != 0 && body.contains("\"orgId\":" + failing);
                exchange.sendResponseHeaders(fail ? 500 : ANSWER.get(), -1);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
