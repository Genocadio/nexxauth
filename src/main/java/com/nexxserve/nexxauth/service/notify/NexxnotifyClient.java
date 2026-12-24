package com.nexxserve.nexxauth.service.notify;

import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationDelivery;
import com.nexxserve.nexxauth.service.notify.NexxnotifyApi.CreateChannelRequest;
import com.nexxserve.nexxauth.service.notify.NexxnotifyApi.CreateFlowRequest;
import com.nexxserve.nexxauth.service.notify.NexxnotifyApi.FlowResponse;
import com.nexxserve.nexxauth.service.notify.NexxnotifyApi.InputContract;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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
    private final NexxnotifyProperties properties;
    private final ObjectMapper objectMapper;
    private final NexxnotifyTokenSigner tokenSigner;

    private volatile long lastHealthCheckMs = 0;
    private volatile boolean lastHealthOk = false;

    public NexxnotifyClient(RestClient.Builder builder, NexxnotifyProperties properties) {
        this(builder, properties, null, null);
    }

    @Autowired
    public NexxnotifyClient(RestClient.Builder builder, NexxnotifyProperties properties,
                            @Autowired(required = false) ObjectMapper objectMapper,
                            @Autowired(required = false) NexxnotifyTokenSigner tokenSigner) {
        this.properties = properties;
        this.tokenSigner = tokenSigner;
        this.objectMapper = objectMapper != null ? objectMapper : JsonMapper.builder()
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.getConnectTimeoutMs());
        requestFactory.setReadTimeout(properties.getReadTimeoutMs());
        builder = builder
                .requestFactory(requestFactory)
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
        this.restClient = builder.build();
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
        if (System.currentTimeMillis() - lastHealthCheckMs < HEALTH_CACHE_TTL_MS) {
            return lastHealthOk;
        }
        synchronized (this) {
            if (System.currentTimeMillis() - lastHealthCheckMs < HEALTH_CACHE_TTL_MS) {
                return lastHealthOk;
            }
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
        }
    }

    /** Configured and healthy (cached). */
    public boolean isAvailable() {
        return isConfigured() && checkHealth();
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
        String orgName = displayName(organisation);
        String text = "Your " + orgName + " verification code is {{code}}.";
        CreateChannelRequest sms = CreateChannelRequest.withContent("sms", Map.of("body", text));

        List<CreateChannelRequest> channels = new ArrayList<>();
        channels.add(CreateChannelRequest.withContent("email", Map.of(
                "subject", "Your " + orgName + " verification code",
                "body", text,
                "html", "<p>Your " + orgName + " verification code is <strong>{{code}}</strong>.</p>")));
        if (includeSms) {
            channels.add(sms);
        }
        CreateFlowRequest request = new CreateFlowRequest(flowId, orgName + " Auth", true,
                new InputContract(false, true, Map.of(
                        "code", Map.of("type", "string", "required", false),
                        "link", Map.of("type", "string", "required", false))),
                channels);

        try {
            restClient.post().uri("/flows").body(request).retrieve().toBodilessEntity();
            log.info("Provisioned nexxnotify flow {} for organisation {}", flowId, organisation.getSlug());
        } catch (HttpClientErrorException.Conflict conflict) {
            log.debug("nexxnotify flow {} already exists for org {}", flowId, organisation.getSlug());
            if (includeSms) {
                upsertSmsChannel(flowId, sms);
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
     * @throws IllegalStateException when nexxnotify is not configured, unreachable,
     *                               rejects the request or reports a failed delivery
     */
    public void sendForOrganisation(Organisation organisation, VerificationDelivery delivery,
                                    VerificationChannel channel, String identifier,
                                    Map<String, Object> variables) {
        if (!isConfigured()) {
            throw new IllegalStateException(
                    "The verification service is not configured; this feature is unavailable");
        }
        boolean hasOrg = organisation != null && organisation.getId() != null;
        String flowId = hasOrg ? organisationFlowId(organisation) : properties.flowIdFor(delivery, channel);
        SendRequest body = new SendRequest(flowId, UUID.randomUUID().toString(),
                hasOrg ? String.valueOf(organisation.getId()) : null, variables, receiverFor(channel, identifier));
        try {
            executeSend(body, flowId, identifier);
        } catch (RestClientResponseException notFound) {
            if (notFound.getStatusCode().value() == 404 && organisation != null) {
                log.info("Flow {} not found for org {}; auto-provisioning and retrying send",
                        flowId, organisation.getSlug());
                ensureOrganisationFlow(organisation, organisation.isPhoneCanLogin());
                executeSend(body, flowId, identifier);
                return;
            }
            throw notFound;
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

    /** One send. A 404 is rethrown as is (unknown flow, the caller provisions);
     * every other failure becomes an {@link IllegalStateException}. */
    private void executeSend(SendRequest body, String flowId, String identifier) {
        try {
            String raw = restClient.post()
                    .uri("/send")
                    .accept(MediaType.APPLICATION_JSON, MediaType.ALL)
                    .body(body)
                    .retrieve()
                    .body(String.class);
            SendResponse response = raw == null || raw.isBlank() ? null
                    : objectMapper.readValue(raw, SendResponse.class);
            if (response == null) {
                throw new IllegalStateException("nexxnotify returned an empty response");
            }
            // Exactly one receiver on one channel is sent, so the send only
            // counts as delivered when at least one result says "sent". An
            // empty result list means no channel matched and nothing went out.
            boolean delivered = response.results() != null
                    && response.results().stream().anyMatch(r -> "sent".equals(r.status()));
            if (!delivered) {
                log.warn("nexxnotify could not deliver flow {} to {}: status={} results={}",
                        flowId, identifier, response.status(), response.results());
                throw new IllegalStateException("The verification could not be delivered. Try a different channel");
            }
            log.debug("nexxnotify delivered flow {} to {} (send id {})", flowId, identifier, response.id());
        } catch (IllegalStateException e) {
            throw e;
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 404) {
                throw e;
            }
            log.warn("nexxnotify send HTTP {} for flow {} to {}: {}",
                    e.getStatusCode().value(), flowId, identifier, e.getResponseBodyAsString());
            throw new IllegalStateException("The verification service returned an error", e);
        } catch (Exception e) {
            log.warn("nexxnotify send failed for flow {} to {}: {}", flowId, identifier, e.getMessage());
            throw new IllegalStateException("The verification service is temporarily unavailable", e);
        }
    }

    private static List<Map<String, Object>> receiverFor(VerificationChannel channel, String identifier) {
        return switch (channel) {
            case EMAIL -> List.of(Map.of("email", identifier));
            case SMS -> List.of(Map.of("phone", identifier));
        };
    }
}
