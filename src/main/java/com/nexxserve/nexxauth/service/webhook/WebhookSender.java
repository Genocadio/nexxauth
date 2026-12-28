package com.nexxserve.nexxauth.service.webhook;

import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.WebhookDelivery;
import com.nexxserve.nexxauth.security.jwt.OrgJwtService;
import com.nexxserve.nexxauth.service.organisation.OrgKeyService;
import com.nexxserve.nexxauth.util.Hashes;
import io.jsonwebtoken.Jwts;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.SystemDefaultDnsResolver;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.util.Timeout;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.io.InterruptedIOException;
import java.security.interfaces.RSAPrivateKey;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/**
 * Sends one webhook attempt. The body goes out exactly as stored, with a
 * bearer token signed by the organisation's key (the one that signs its
 * access tokens, verifiable at its JWKS) that carries:
 * <ul>
 *   <li>{@code type=org-webhook}, a 60-second expiry and a fresh {@code jti}</li>
 *   <li>{@code event}, {@code eventId} (also the {@code X-Webhook-Id} header,
 *       the same on every retry, so receivers can drop repeats)</li>
 *   <li>{@code bodySha256}: base64url SHA-256 of the exact body bytes. A
 *       receiver must check it, so a captured token cannot carry another body.</li>
 * </ul>
 */
@Component
public class WebhookSender {

    static final String WEBHOOK_TYPE = "org-webhook";

    private final RestClient tenantClient;
    private final RestClient operatorClient;
    private final OrgKeyService orgKeyService;
    private final WebhookTargets targets;
    private final String issuer;

    public WebhookSender(RestClient.Builder builder, OrgKeyService orgKeyService, WebhookTargets targets,
                         @Value("${app.jwt.issuer:nexxauth}") String issuer,
                         @Value("${app.auth-webhooks.connect-timeout-ms:1500}") int connectTimeoutMs,
                         @Value("${app.auth-webhooks.read-timeout-ms:2500}") int readTimeoutMs) {
        this.orgKeyService = orgKeyService;
        this.targets = targets;
        this.issuer = issuer == null || issuer.isBlank() ? "nexxauth" : issuer;
        // Tenants' receivers are reached only at the public addresses checked
        // while connecting; the operator's shared receiver may be internal.
        this.tenantClient = client(builder, connectTimeoutMs, readTimeoutMs, new PublicAddressDnsResolver());
        this.operatorClient = client(builder, connectTimeoutMs, readTimeoutMs, SystemDefaultDnsResolver.INSTANCE);
    }

    /** Never follows redirects: a receiver could otherwise bounce the POST to an internal address. */
    private static RestClient client(RestClient.Builder builder, int connectTimeoutMs, int readTimeoutMs,
                                     DnsResolver dnsResolver) {
        ConnectionConfig timeouts = ConnectionConfig.custom()
                .setConnectTimeout(Timeout.ofMilliseconds(connectTimeoutMs))
                .setSocketTimeout(Timeout.ofMilliseconds(readTimeoutMs))
                .build();
        CloseableHttpClient httpClient = HttpClients.custom()
                .setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create()
                        .setDnsResolver(dnsResolver)
                        .setDefaultConnectionConfig(timeouts)
                        .setMaxConnTotal(32)
                        .setMaxConnPerRoute(2)
                        .build())
                .setDefaultRequestConfig(RequestConfig.custom()
                        .setResponseTimeout(Timeout.ofMilliseconds(readTimeoutMs)).build())
                .disableRedirectHandling()
                .disableAutomaticRetries()
                .disableCookieManagement()
                .build();
        return builder.clone()
                .requestFactory(new HttpComponentsClientHttpRequestFactory(httpClient))
                .defaultHeader("X-Webhook-Source", "nexxauth")
                .build();
    }

    /** One attempt; returns null when the receiver accepted it, otherwise why it failed. */
    public String send(WebhookDelivery delivery, int attempt) {
        WebhookTargets.Target target;
        switch (targets.resolve(delivery)) {
            case WebhookTargets.Send send -> target = send.target();
            case WebhookTargets.Unsendable unsendable -> {
                return unsendable.reason();
            }
        }
        RestClient client = target.tenantOwned() ? tenantClient : operatorClient;
        try {
            client.post()
                    .uri(target.url())
                    .header("Authorization", "Bearer " + token(delivery))
                    .header("X-Webhook-Id", delivery.getEventId())
                    .header("X-Webhook-Attempt", String.valueOf(attempt))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(delivery.getPayload())
                    .retrieve()
                    .toBodilessEntity();
            return null;
        } catch (RestClientResponseException e) {
            return "Receiver answered HTTP " + e.getStatusCode().value();
        } catch (ResourceAccessException e) {
            return e.getCause() instanceof InterruptedIOException ? "Receiver timed out" : "Receiver unreachable";
        } catch (RuntimeException e) {
            return "Could not send: " + e.getClass().getSimpleName();
        }
    }

    static String bodyHash(String payload) {
        return Hashes.sha256Base64Url(payload);
    }

    private String token(WebhookDelivery delivery) {
        Organisation organisation = delivery.getOrganisation();
        var signingKey = orgKeyService.activeKey(organisation);
        RSAPrivateKey privateKey = orgKeyService.privateKeyOf(signingKey);
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(delivery.getSubject())
                .issuer(issuer)
                .claim("type", WEBHOOK_TYPE)
                .claim("orgId", organisation.getId())
                .claim("orgSlug", organisation.getSlug())
                .audience().add(OrgJwtService.audienceOf(organisation.getId())).and()
                .claim("event", delivery.getEvent())
                .claim("eventId", delivery.getEventId())
                .claim("reason", delivery.getReason())
                .claim("bodySha256", bodyHash(delivery.getPayload()))
                .id(UUID.randomUUID().toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(60)))
                .signWith(privateKey, Jwts.SIG.RS256)
                .header().keyId(signingKey.getKid()).and()
                .compact();
    }
}
