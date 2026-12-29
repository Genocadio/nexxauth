package com.nexxserve.nexxauth.service.notify;

import com.nexxserve.nexxauth.service.monitoring.OperationsMetrics;
import com.nexxserve.nexxauth.entity.NotificationFailureCode;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationDelivery;
import com.nexxserve.nexxauth.service.notify.NexxnotifyApi.CreateChannelRequest;
import com.nexxserve.nexxauth.service.notify.NexxnotifyApi.CreateFlowRequest;
import com.nexxserve.nexxauth.service.notify.NexxnotifyApi.FlowResponse;
import com.nexxserve.nexxauth.service.notify.NexxnotifyApi.SendRequest;
import com.nexxserve.nexxauth.service.notify.NexxnotifyApi.SendResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import com.nexxserve.nexxauth.entity.NotifyChannel;
import com.nexxserve.nexxauth.service.platform.PlatformServicePolicy;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * HTTP client of nexxnotify, the service that delivers codes and links by
 * email and SMS. Each organisation has its own flow ({@code org_<id>_auth}),
 * provisioned on first use. Every request carries a fresh signed token
 * ({@link NexxnotifyTokenSigner}) and/or the static API key.
 */
@Component
public class NexxnotifyClient {

    private static final Logger log = LoggerFactory.getLogger(NexxnotifyClient.class);
    private static final long HEALTH_CACHE_TTL_MS = 15_000;

    private final RestClient restClient;
    /** Same as {@link #restClient} with the shorter send read timeout. */
    private final RestClient sendClient;
    private final NexxnotifyProperties properties;
    private final ObjectMapper objectMapper;
    private final NexxnotifyTokenSigner tokenSigner;

    /** How long a send waits for a free slot before answering "busy". */
    private static final long SEND_SLOT_WAIT_MS = 2_000;

    private volatile long lastHealthCheckMs = 0;
    private volatile boolean lastHealthOk = false;
    private final AtomicBoolean healthCheckRunning = new AtomicBoolean();
    private final Semaphore sendSlots;
    private PlatformServicePolicy servicePolicy;
    private final OperationsMetrics metrics;

    public NexxnotifyClient(RestClient.Builder builder, NexxnotifyProperties properties) {
        this(builder, properties, null, null, null);
    }

    @Autowired
    public NexxnotifyClient(RestClient.Builder builder, NexxnotifyProperties properties,
                            @Autowired(required = false) ObjectMapper objectMapper,
                            @Autowired(required = false) NexxnotifyTokenSigner tokenSigner,
                            @Autowired(required = false) OperationsMetrics metrics) {
        this.properties = properties;
        this.metrics = metrics;
        this.tokenSigner = tokenSigner;
        int sendLimit = Math.max(1, properties.getMaxConcurrentSends());
        this.sendSlots = new Semaphore(sendLimit);
        if (metrics != null) {
            metrics.watchSends(() -> sendLimit - sendSlots.availablePermits(), sendLimit);
        }
        this.objectMapper = objectMapper != null ? objectMapper : JsonMapper.builder()
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
        // A copy: the interceptor below adds NexxNotify's credentials, which must
        // never reach a client built from the caller's builder.
        builder = builder.clone()
                .defaultHeaders(headers -> {
                    headers.setContentType(MediaType.APPLICATION_JSON);
                    headers.setAccept(List.of(MediaType.APPLICATION_JSON, MediaType.ALL));
                })
                .requestInterceptor((request, body, execution) -> {
                    // A fresh, single-use signed token for every request.
                    if (this.tokenSigner != null && this.tokenSigner.isConfigured()) {
                        String token = this.tokenSigner.generateToken();
                        if (token != null) {
                            request.getHeaders().setBearerAuth(token);
                        }
                    }
                    if (properties.getApiKey() != null && !properties.getApiKey().isBlank()) {
                        request.getHeaders().set("X-Api-Key", properties.getApiKey());
                    }
                    return execution.execute(request, body);
                });
        if (isConfigured()) {
            builder = builder.baseUrl(properties.getBaseUrl());
        }
        this.restClient = builder.clone().requestFactory(timeouts(properties.getReadTimeoutMs())).build();
        this.sendClient = builder.clone().requestFactory(timeouts(properties.getSendReadTimeoutMs())).build();
    }

    private SimpleClientHttpRequestFactory timeouts(int readTimeoutMs) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.getConnectTimeoutMs());
        requestFactory.setReadTimeout(readTimeoutMs);
        return requestFactory;
    }

    /** Whether a nexxnotify base URL is configured. When {@code false}, the
     * features that deliver codes/links through this client are unavailable. */
    public boolean isConfigured() {
        return properties.getBaseUrl() != null && !properties.getBaseUrl().isBlank();
    }

    /**
     * {@code GET /healthz} answered 2xx. The endpoint is public (no API key).
     * Cached for 15 seconds so guards and UI polling do not hammer the service.
     */
    public boolean checkHealth() {
        if (!isConfigured()) return false;
        // One caller refreshes a stale answer; everyone else gets the last one
        // at once instead of queueing behind a slow nexxnotify.
        if (System.currentTimeMillis() - lastHealthCheckMs < HEALTH_CACHE_TTL_MS
                || !healthCheckRunning.compareAndSet(false, true)) {
            return lastHealthOk;
        }
        try {
            boolean ok;
            try {
                ok = restClient.get().uri("/healthz").retrieve().toBodilessEntity()
                        .getStatusCode().is2xxSuccessful();
            } catch (Exception e) {
                log.warn("nexxnotify health check failed: {}", e.getMessage());
                ok = false;
            }
            lastHealthOk = ok;
            lastHealthCheckMs = System.currentTimeMillis();
            return ok;
        } finally {
            healthCheckRunning.set(false);
        }
    }

    /** Configured and healthy (cached). */
    public boolean isAvailable() {
        return isConfigured() && checkHealth();
    }

    /** The flow console (platform) accounts' codes are sent through, in NexxNotify's shared setup. */
    public static final String CONSOLE_FLOW_ID = "nexxauth_console";

    /**
     * Emails {@code code} to a console account through the console flow, with
     * no tenant (NexxNotify's shared providers), creating the flow and retrying
     * once if NexxNotify does not know it.
     *
     * @throws NotificationSendException when nexxnotify is not configured, unreachable,
     *                                   rejects the request or reports a failed delivery
     */
    public SendReceipt sendForPlatformUser(String email, String code) {
        return sendToConsoleAccount(CONSOLE_FLOW_ID, NexxnotifyMessages.consoleFlow(CONSOLE_FLOW_ID), email,
                Map.of("code", code));
    }

    /** The flow of notices to console accounts. */
    public static final String CONSOLE_NOTICE_FLOW_ID = "nexxauth_console_notice";

    /**
     * Emails a notice ({@code title} as the subject, {@code message} as the
     * text) to a console account, as {@link #sendForPlatformUser} does codes.
     *
     * @throws NotificationSendException as {@link #sendForPlatformUser}
     */
    public SendReceipt sendNoticeToPlatformUser(String email, String title, String message) {
        return sendToConsoleAccount(CONSOLE_NOTICE_FLOW_ID, NexxnotifyMessages.consoleNoticeFlow(CONSOLE_NOTICE_FLOW_ID),
                email, Map.of("title", title, "message", message));
    }

    private SendReceipt sendToConsoleAccount(String flowId, CreateFlowRequest flow, String email,
                                             Map<String, Object> variables) {
        if (!isConfigured()) {
            throw new NotificationSendException(NotificationFailureCode.SERVICE_UNAVAILABLE,
                    "The verification service is not configured; this feature is unavailable");
        }
        acquireSendSlot();
        try {
            SendRequest body = new SendRequest(flowId, UUID.randomUUID().toString(), null,
                    variables, NexxnotifyMessages.receiverFor(VerificationChannel.EMAIL, email));
            try {
                return executeSend(body, flowId, email);
            } catch (RestClientResponseException notFound) {
                log.info("Flow {} not found; provisioning it and retrying the send", flowId);
                ensureFlow(flowId, flow);
                try {
                    return executeSend(body, flowId, email);
                } catch (RestClientResponseException stillMissing) {
                    throw rejected(stillMissing, flowId, email);
                }
            }
        } finally {
            sendSlots.release();
        }
    }

    /** Creates a console flow; one that already exists is left as it is. Failures are logged. */
    private void ensureFlow(String flowId, CreateFlowRequest flow) {
        try {
            restClient.post().uri("/flows").body(flow).retrieve().toBodilessEntity();
            log.info("Provisioned nexxnotify flow {}", flowId);
        } catch (HttpClientErrorException.Conflict conflict) {
            log.debug("nexxnotify flow {} already exists", flowId);
        } catch (RuntimeException e) {
            log.warn("Failed to provision nexxnotify flow {}: {}", flowId, e.getMessage());
        }
    }

    /** Deterministic flow id of an organisation in nexxnotify. */
    public static String organisationFlowId(Organisation organisation) {
        return "org_" + organisation.getId() + "_auth";
    }

    static String displayName(Organisation organisation) {
        return organisation.getName() != null && !organisation.getName().isBlank()
                ? organisation.getName() : organisation.getSlug();
    }

    /**
     * Creates the organisation's flow: email always, SMS when {@code includeSms}
     * (phone sign-in or verification in use). If it already exists, only the SMS
     * channel is upserted. Failures are logged, never thrown.
     */
    public void ensureOrganisationFlow(Organisation organisation, boolean includeSms) {
        if (!isConfigured() || organisation == null || organisation.getId() == null) {
            return;
        }
        String flowId = organisationFlowId(organisation);
        CreateFlowRequest request = NexxnotifyMessages.authFlow(organisation, flowId, includeSms);

        try {
            restClient.post().uri("/flows").body(request).retrieve().toBodilessEntity();
            log.info("Provisioned nexxnotify flow {} for organisation {}", flowId, organisation.getSlug());
        } catch (HttpClientErrorException.Conflict conflict) {
            log.debug("nexxnotify flow {} already exists for org {}", flowId, organisation.getSlug());
            if (includeSms) {
                upsertSmsChannel(flowId, NexxnotifyMessages.smsChannel(organisation));
            }
        } catch (Exception e) {
            log.warn("Failed to provision nexxnotify flow {} for org {}: {}",
                    flowId, organisation.getSlug(), e.getMessage());
        }
    }

    /** Adds the SMS channel to an existing flow; a failure only means SMS stays off. */
    private void upsertSmsChannel(String flowId, CreateChannelRequest sms) {
        try {
            upsertChannel(flowId, sms);
        } catch (RuntimeException e) {
            log.debug("Could not upsert SMS channel for flow {}: {}", flowId, e.getMessage());
        }
    }

    /**
     * Delivers {@code variables} to {@code identifier} through the organisation's
     * flow, provisioning the flow and retrying once if nexxnotify does not know it.
     *
     * @return the send's id and how far it got
     * @throws NotificationSendException when nexxnotify is not configured, unreachable,
     *                                   rejects the request or reports a failed delivery
     */
    public SendReceipt sendForOrganisation(Organisation organisation, VerificationDelivery delivery,
                                    VerificationChannel channel, String identifier,
                                    Map<String, Object> variables) {
        if (!isConfigured()) {
            throw new NotificationSendException(NotificationFailureCode.SERVICE_UNAVAILABLE,
                    "The verification service is not configured; this feature is unavailable");
        }
        requireChannelOpen(organisation, channel);
        acquireSendSlot();
        try {
            return send(organisation, delivery, channel, identifier, variables);
        } finally {
            sendSlots.release();
        }
    }

    /** Set by Spring; unit tests that build the client by hand leave every channel open. */
    @Autowired(required = false)
    void setServicePolicy(PlatformServicePolicy servicePolicy) {
        this.servicePolicy = servicePolicy;
    }

    /** Refuses a send the system owner or the platform has switched off. */
    private void requireChannelOpen(Organisation organisation, VerificationChannel channel) {
        if (servicePolicy == null || organisation == null || organisation.getPlatform() == null) {
            return;
        }
        NotifyChannel notifyChannel = NotifyChannel.of(channel);
        if (!servicePolicy.channelUsable(organisation.getPlatform().getId(), notifyChannel)) {
            throw new NotificationSendException(NotificationFailureCode.SERVICE_UNAVAILABLE,
                    "Sending by " + notifyChannel.apiName() + " is turned off for this platform");
        }
    }

    private void acquireSendSlot() {
        try {
            if (sendSlots.tryAcquire(SEND_SLOT_WAIT_MS, TimeUnit.MILLISECONDS)) {
                return;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        log.warn("nexxnotify send refused: {} sends already in flight", properties.getMaxConcurrentSends());
        if (metrics != null) {
            metrics.sendRefused();
        }
        throw new NotificationSendException(NotificationFailureCode.SERVICE_UNAVAILABLE,
                "The verification service is busy; try again shortly");
    }

    private SendReceipt send(Organisation organisation, VerificationDelivery delivery, VerificationChannel channel,
                             String identifier, Map<String, Object> variables) {
        boolean hasOrg = organisation != null && organisation.getId() != null;
        String flowId = hasOrg ? organisationFlowId(organisation) : properties.flowIdFor(delivery, channel);
        SendRequest body = new SendRequest(flowId, UUID.randomUUID().toString(),
                hasOrg ? String.valueOf(organisation.getId()) : null, variables, NexxnotifyMessages.receiverFor(channel, identifier));
        try {
            return executeSend(body, flowId, identifier);
        } catch (RestClientResponseException notFound) {
            if (organisation == null) {
                throw rejected(notFound, flowId, identifier);
            }
            log.info("Flow {} not found for org {}; auto-provisioning and retrying send",
                    flowId, organisation.getSlug());
            ensureOrganisationFlow(organisation, organisation.isPhoneCanLogin());
            try {
                return executeSend(body, flowId, identifier);
            } catch (RestClientResponseException stillMissing) {
                throw rejected(stillMissing, flowId, identifier);
            }
        }
    }

    /** {@code GET /flows/{id}}; null when the body is empty. 404 propagates. */
    FlowResponse fetchFlow(String flowId) {
        String raw = restClient.get()
                .uri("/flows/{id}", flowId)
                .accept(MediaType.APPLICATION_JSON, MediaType.ALL)
                .retrieve()
                .body(String.class);
        return raw == null || raw.isBlank() ? null : objectMapper.readValue(raw, FlowResponse.class);
    }

    /** {@code POST /flows/{id}/channels}: creates or replaces one channel of a flow. */
    void upsertChannel(String flowId, CreateChannelRequest channel) {
        restClient.post().uri("/flows/{id}/channels", flowId).body(channel).retrieve().toBodilessEntity();
    }

    /**
     * The latest report on a send ({@code GET /sends/{id}}): empty when
     * nexxnotify does not know the send (or does not offer the lookup); still
     * {@code SENT} when it has nothing final, or nothing nexxauth understands.
     *
     * @throws NotificationSendException when nexxnotify cannot be reached
     */
    public Optional<DeliveryReport> sendStatus(String sendId, VerificationChannel channel) {
        if (!isConfigured()) {
            return Optional.empty();
        }
        SendResponse response;
        try {
            String raw = restClient.get().uri("/sends/{id}", sendId).retrieve().body(String.class);
            response = raw == null || raw.isBlank() ? null : objectMapper.readValue(raw, SendResponse.class);
        } catch (HttpClientErrorException.NotFound | HttpClientErrorException.MethodNotAllowed unknown) {
            return Optional.empty();
        } catch (RuntimeException e) {
            throw new NotificationSendException(NotificationFailureCode.SERVICE_UNAVAILABLE,
                    "nexxnotify could not be asked about send " + sendId, e);
        }
        return response == null ? Optional.empty() : Optional.of(NexxnotifyMessages.reportFor(response, channel));
    }

    /** One send. A 404 is rethrown as is (unknown flow, the caller provisions);
     * every other failure becomes a {@link NotificationSendException}. */
    private SendReceipt executeSend(SendRequest body, String flowId, String identifier) {
        SendResponse response;
        try {
            String raw = sendClient.post()
                    .uri("/send")
                    .accept(MediaType.APPLICATION_JSON, MediaType.ALL)
                    .body(body)
                    .retrieve()
                    .body(String.class);
            response = raw == null || raw.isBlank() ? null : objectMapper.readValue(raw, SendResponse.class);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 404) {
                throw e;
            }
            throw rejected(e, flowId, identifier);
        } catch (RuntimeException e) {
            log.warn("nexxnotify send failed for flow {} to {}: {}", flowId, identifier, e.getMessage());
            throw new NotificationSendException(NotificationFailureCode.SERVICE_UNAVAILABLE,
                    "The verification service is temporarily unavailable", e);
        }
        if (response == null) {
            throw new NotificationSendException(NotificationFailureCode.REJECTED,
                    "nexxnotify returned an empty response");
        }
        try {
            SendReceipt receipt = NexxnotifyMessages.receiptOf(response);
            log.debug("nexxnotify sent flow {} to {} (send id {})", flowId, identifier, receipt.sendId());
            return receipt;
        } catch (NotificationSendException notDelivered) {
            log.warn("nexxnotify could not deliver flow {} to {}: status={} results={}",
                    flowId, identifier, response.status(), response.results());
            throw notDelivered;
        }
    }

    private static NotificationSendException rejected(RestClientResponseException e, String flowId,
                                                      String identifier) {
        log.warn("nexxnotify send HTTP {} for flow {} to {}: {}",
                e.getStatusCode().value(), flowId, identifier, e.getResponseBodyAsString());
        return new NotificationSendException(NotificationFailureCode.REJECTED,
                "The verification service returned an error", e);
    }
}
