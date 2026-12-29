package com.nexxserve.nexxauth.security;

import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Raises alerts on security events that already reach the audit log, so that
 * someone hears about them instead of finding them later:
 * <ul>
 *   <li>at once: refresh-token reuse (a stolen session), an account claimed
 *       by its address owner (a pre-registration attempt), a revoked signing
 *       key;</li>
 *   <li>on bursts: {@value #LOCKOUT_BURST} account lockouts within
 *       {@code 10} minutes (password spraying), {@value #RATE_LIMIT_BURST}
 *       rate-limit rejections within {@code 5} minutes (credential
 *       stuffing or a flood).</li>
 * </ul>
 * Each alert is a {@code SECURITY_ALERT} line in the application log (point a
 * log-drain alert at it) and, when {@code app.security-alerts.webhook-url}
 * ({@code SECURITY_ALERT_WEBHOOK_URL}) is set, a JSON POST with {@code text}
 * and {@code content} fields, which Slack and Discord incoming webhooks
 * accept. The same alert is not repeated within {@value #REPEAT_MINUTES}
 * minutes. Delivery is asynchronous and best-effort.
 */
@Component
public class SecurityAlerts {

    private static final Logger log = LoggerFactory.getLogger("SECURITY_ALERT");
    static final int LOCKOUT_BURST = 5;
    static final int RATE_LIMIT_BURST = 50;
    static final int REPEAT_MINUTES = 10;

    private static final Map<String, String> IMMEDIATE = Map.of(
            "PLATFORM_TOKEN_REUSE", "A console refresh token was reused: a session was probably stolen and has been revoked",
            "ORG_TOKEN_REUSE", "An organisation refresh token was reused: a session was probably stolen and has been revoked",
            "ORG_ACCOUNT_CLAIMED", "An address owner signed in to an account whose password someone else set: sessions revoked, password removed",
            "ORG_KEY_REVOKED", "An organisation signing key was revoked");

    private final RestClient restClient;
    private final String webhookUrl;
    private final Map<String, Instant> lastSent = new ConcurrentHashMap<>();
    private final Deque<Instant> lockouts = new ArrayDeque<>();
    private final Deque<Instant> rateLimited = new ArrayDeque<>();
    private final AtomicInteger raised = new AtomicInteger();

    /** Alerts raised since startup (for tests and health output). */
    int raisedCount() {
        return raised.get();
    }

    public SecurityAlerts(RestClient.Builder builder,
                          @Value("${app.security-alerts.webhook-url:}") String webhookUrl) {
        this.webhookUrl = webhookUrl == null ? "" : webhookUrl.trim();
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(3000);
        this.restClient = builder.clone().requestFactory(factory).build();
    }

    /** Called for every audit event; cheap for events that are not watched. */
    public void onEvent(String event, String organisation, String detail) {
        if (event == null) return;
        String immediate = IMMEDIATE.get(event);
        if (immediate != null) {
            raise(event + "|" + organisation, immediate, event, organisation, detail);
        } else if ("ACCOUNT_LOCKED".equals(event)) {
            int n = countInWindow(lockouts, Duration.ofMinutes(10));
            if (n >= LOCKOUT_BURST) {
                raise("lockout-burst", n + " accounts locked in the last 10 minutes (possible password spraying)",
                        event, organisation, detail);
            }
        } else if ("RATE_LIMIT_EXCEEDED".equals(event)) {
            int n = countInWindow(rateLimited, Duration.ofMinutes(5));
            if (n >= RATE_LIMIT_BURST) {
                raise("rate-limit-burst", n + " requests rejected by rate limits in the last 5 minutes "
                        + "(possible credential stuffing or flood)", event, organisation, detail);
            }
        }
    }

    private static int countInWindow(Deque<Instant> window, Duration length) {
        Instant now = Instant.now();
        synchronized (window) {
            window.addLast(now);
            while (!window.isEmpty() && window.peekFirst().isBefore(now.minus(length))) {
                window.removeFirst();
            }
            return window.size();
        }
    }

    private void raise(String dedupKey, String summary, String event, String organisation, String detail) {
        Instant now = Instant.now();
        Instant previous = lastSent.get(dedupKey);
        if (previous != null && previous.isAfter(now.minus(Duration.ofMinutes(REPEAT_MINUTES)))) {
            return;
        }
        lastSent.put(dedupKey, now);
        raised.incrementAndGet();
        String org = organisation == null ? "-" : organisation;
        log.warn("SECURITY_ALERT event={} organisation={} summary=\"{}\" detail=\"{}\"",
                event, org, summary, detail == null ? "-" : detail);
        if (webhookUrl.isEmpty()) return;
        String text = "[nexxauth] " + summary + " (event " + event + ", organisation " + org + ")";
        Thread.ofVirtual().name("security-alert").start(() -> {
            try {
                restClient.post().uri(webhookUrl)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of("text", text, "content", text))
                        .retrieve().toBodilessEntity();
            } catch (Exception e) {
                log.warn("Security alert delivery failed: {}", e.getMessage());
            }
        });
    }
}
