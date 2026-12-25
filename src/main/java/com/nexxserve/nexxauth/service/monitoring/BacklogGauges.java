package com.nexxserve.nexxauth.service.monitoring;

import com.nexxserve.nexxauth.entity.PaymentStatus;
import com.nexxserve.nexxauth.entity.WebhookStatus;
import com.nexxserve.nexxauth.repository.PaymentRepository;
import com.nexxserve.nexxauth.repository.WebhookDeliveryRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Work waiting across all tenants: open payments, payments flagged for review,
 * and queued webhooks, with the age of the oldest of each. Counted every 30
 * seconds, so a scrape never touches the database.
 */
@Component
public class BacklogGauges {

    private static final Logger log = LoggerFactory.getLogger(BacklogGauges.class);

    private final PaymentRepository payments;
    private final WebhookDeliveryRepository webhooks;
    private final Clock clock;
    private final AtomicLong pendingPayments = new AtomicLong();
    private final AtomicLong oldestPendingPaymentSeconds = new AtomicLong();
    private final AtomicLong paymentsNeedingReview = new AtomicLong();
    private final AtomicLong queuedWebhooks = new AtomicLong();
    private final AtomicLong oldestQueuedWebhookSeconds = new AtomicLong();

    @Autowired
    public BacklogGauges(PaymentRepository payments, WebhookDeliveryRepository webhooks, MeterRegistry registry) {
        this(payments, webhooks, registry, Clock.systemUTC());
    }

    BacklogGauges(PaymentRepository payments, WebhookDeliveryRepository webhooks, MeterRegistry registry,
                  Clock clock) {
        this.payments = payments;
        this.webhooks = webhooks;
        this.clock = clock;
        gauge(registry, "nexxauth.payments.pending", "Payments still PENDING", pendingPayments);
        gauge(registry, "nexxauth.payments.pending.oldest.seconds",
                "Age of the oldest PENDING payment (0 when none)", oldestPendingPaymentSeconds);
        gauge(registry, "nexxauth.payments.needs_review",
                "Payments flagged for review (a late success after FAILED or EXPIRED)", paymentsNeedingReview);
        gauge(registry, "nexxauth.webhooks.queued", "Webhook deliveries waiting for an attempt", queuedWebhooks);
        gauge(registry, "nexxauth.webhooks.queued.oldest.seconds",
                "Age of the oldest queued webhook delivery (0 when none)", oldestQueuedWebhookSeconds);
    }

    @Scheduled(initialDelayString = "${app.monitoring.backlog-interval-ms:30000}",
            fixedDelayString = "${app.monitoring.backlog-interval-ms:30000}")
    public void refresh() {
        try {
            Instant now = clock.instant();
            pendingPayments.set(payments.countByStatus(PaymentStatus.PENDING));
            oldestPendingPaymentSeconds.set(ageSeconds(payments.oldestCreatedAt(PaymentStatus.PENDING), now));
            paymentsNeedingReview.set(payments.countByNeedsReviewTrue());
            queuedWebhooks.set(webhooks.countByStatus(WebhookStatus.PENDING));
            oldestQueuedWebhookSeconds.set(ageSeconds(webhooks.oldestCreatedAt(WebhookStatus.PENDING), now));
        } catch (DataAccessException e) {
            // Keep the last values; the next round tries again.
            log.warn("Could not count the backlog: {}", e.getMessage());
        }
    }

    private static long ageSeconds(Instant since, Instant now) {
        return since == null ? 0 : Math.max(0, Duration.between(since, now).toSeconds());
    }

    private static void gauge(MeterRegistry registry, String name, String description, AtomicLong value) {
        Gauge.builder(name, value, AtomicLong::get).description(description).register(registry);
    }
}
