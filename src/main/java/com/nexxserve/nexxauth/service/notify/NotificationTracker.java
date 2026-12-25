package com.nexxserve.nexxauth.service.notify;

import com.nexxserve.nexxauth.service.monitoring.OperationsMetrics;
import com.nexxserve.nexxauth.entity.NotificationDelivery;
import com.nexxserve.nexxauth.entity.NotificationStatus;
import com.nexxserve.nexxauth.repository.NotificationDeliveryRepository;
import com.nexxserve.nexxauth.service.webhook.WebhookOutbox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The one place a notification's delivery status changes, whether nexxnotify
 * pushed the report or a poll found it. Reports may arrive twice, late or out
 * of order: a final status ({@code DELIVERED}, {@code FAILED}) is never
 * changed again, so repeats and stragglers are harmless.
 */
@Component
public class NotificationTracker {

    private static final Logger log = LoggerFactory.getLogger(NotificationTracker.class);
    /** Waits between polls: quick at first (SMS reports usually come within a minute), then sparse. */
    static final List<Duration> CHECK_DELAYS = List.of(Duration.ofMinutes(1), Duration.ofMinutes(2),
            Duration.ofMinutes(5), Duration.ofMinutes(15), Duration.ofMinutes(30), Duration.ofHours(1),
            Duration.ofHours(3));

    private final NotificationDeliveryRepository repository;
    private final WebhookOutbox webhooks;
    private final TransactionTemplate transactions;
    private final DeliveryStatusProperties properties;
    private final OperationsMetrics metrics;

    public NotificationTracker(NotificationDeliveryRepository repository, WebhookOutbox webhooks,
                               TransactionTemplate transactions, DeliveryStatusProperties properties,
                               OperationsMetrics metrics) {
        this.metrics = metrics;
        this.repository = repository;
        this.webhooks = webhooks;
        this.transactions = transactions;
        this.properties = properties;
    }

    /** When to first ask about a notification just sent; null when it is final or cannot be asked about. */
    public Instant firstCheck(NotificationStatus status, String sendId, Instant now) {
        boolean trackable = status == NotificationStatus.SENT && sendId != null && properties.polling();
        return trackable ? now.plus(CHECK_DELAYS.getFirst()) : null;
    }

    /** Applies a report; returns whether the notification changed. */
    public boolean apply(NotificationDelivery delivery, DeliveryReport report, Instant now) {
        if (delivery.getStatus() != NotificationStatus.SENT) {
            return false;
        }
        if (!report.isFinal()) {
            checkLater(delivery, now);
            return false;
        }
        delivery.setStatus(report.status());
        delivery.setFailureCode(report.failureCode());
        delivery.setCompletedAt(now);
        delivery.setNextCheckAt(null);
        try {
            transactions.executeWithoutResult(tx -> {
                NotificationDelivery stored = repository.save(delivery);
                notifyTenant(stored);
            });
            metrics.notificationFinished(delivery.getStatus(), delivery.getFailureCode());
            return true;
        } catch (ObjectOptimisticLockingFailureException concurrent) {
            log.debug("Notification {} was updated concurrently; keeping the stored report", delivery.getId());
            return false;
        }
    }

    /** Schedules the next poll, or stops tracking once the window has passed. */
    public void checkLater(NotificationDelivery delivery, Instant now) {
        int attempts = delivery.getCheckAttempts() + 1;
        Instant next = now.plus(CHECK_DELAYS.get(Math.min(attempts, CHECK_DELAYS.size() - 1)));
        boolean windowOver = delivery.getCreatedAt() == null
                || next.isAfter(delivery.getCreatedAt().plus(properties.trackingWindow()));
        delivery.setCheckAttempts(attempts);
        delivery.setNextCheckAt(windowOver || !properties.polling() ? null : next);
        save(delivery);
    }

    /** nexxnotify cannot tell us about this send: SENT is its last word. */
    public void stopTracking(NotificationDelivery delivery) {
        delivery.setNextCheckAt(null);
        save(delivery);
    }

    private void save(NotificationDelivery delivery) {
        try {
            repository.save(delivery);
        } catch (ObjectOptimisticLockingFailureException concurrent) {
            log.debug("Notification {} was updated concurrently; skipping its schedule", delivery.getId());
        }
    }

    /** Queues {@code NOTIFICATION_DELIVERED} or {@code NOTIFICATION_FAILED} for the tenant's own receiver. */
    private void notifyTenant(NotificationDelivery delivery) {
        Map<String, Object> data = new HashMap<>();
        data.put("notificationId", delivery.getId());
        data.put("orgId", delivery.getOrganisation().getId());
        data.put("purpose", delivery.getPurpose().name());
        data.put("channel", delivery.getChannel().name());
        data.put("recipient", delivery.getRecipient());
        data.put("status", delivery.getStatus().name());
        data.put("failureCode", delivery.getFailureCode() == null ? null : delivery.getFailureCode().name());
        data.put("failureReason", delivery.getFailureCode() == null ? null : delivery.getFailureCode().message());
        webhooks.notificationEvent(delivery.getOrganisation(), delivery.getId(),
                "NOTIFICATION_" + delivery.getStatus().name(), delivery.getStatus().name(), data);
    }
}
