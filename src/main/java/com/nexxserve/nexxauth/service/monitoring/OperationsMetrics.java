package com.nexxserve.nexxauth.service.monitoring;

import com.nexxserve.nexxauth.entity.NotificationFailureCode;
import com.nexxserve.nexxauth.entity.NotificationStatus;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.function.IntSupplier;

/**
 * Counters for what goes wrong while serving tenants, at
 * {@code /actuator/prometheus}. Tags never name a tenant: counts are for the
 * operator, and per-tenant detail is in the tenant's own records.
 */
@Component
public class OperationsMetrics {

    /** How a webhook attempt ended. */
    public enum WebhookOutcome { DELIVERED, RETRYING, GAVE_UP }

    private final MeterRegistry registry;
    private final Counter sendsRefused;

    public OperationsMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.sendsRefused = Counter.builder("nexxauth.notifications.sends.refused")
                .description("Sends refused at once because the concurrent-send limit was full")
                .register(registry);
    }

    public void webhookAttempt(WebhookOutcome outcome) {
        Counter.builder("nexxauth.webhooks.attempts")
                .description("Webhook delivery attempts by outcome")
                .tag("outcome", outcome.name().toLowerCase(Locale.ROOT))
                .register(registry).increment();
    }

    /** A notification reached a final status; {@code code} is null unless it failed. */
    public void notificationFinished(NotificationStatus status, NotificationFailureCode code) {
        Counter.builder("nexxauth.notifications.finished")
                .description("Notifications that reached a final status, by status and failure reason")
                .tag("status", status.name())
                .tag("reason", code == null ? "none" : code.name())
                .register(registry).increment();
    }

    public void sendRefused() {
        sendsRefused.increment();
    }

    /** Publishes how many sends are in flight against the limit. */
    public void watchSends(IntSupplier inFlight, int limit) {
        Gauge.builder("nexxauth.notifications.sends.in_flight", inFlight::getAsInt)
                .description("Sends waiting on nexxnotify right now")
                .register(registry);
        Gauge.builder("nexxauth.notifications.sends.limit", () -> limit)
                .description("NEXXNOTIFY_MAX_CONCURRENT_SENDS")
                .register(registry);
    }
}
