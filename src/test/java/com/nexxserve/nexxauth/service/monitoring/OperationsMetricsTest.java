package com.nexxserve.nexxauth.service.monitoring;

import com.nexxserve.nexxauth.entity.NotificationFailureCode;
import com.nexxserve.nexxauth.entity.NotificationStatus;
import com.nexxserve.nexxauth.entity.PaymentStatus;
import com.nexxserve.nexxauth.entity.WebhookStatus;
import com.nexxserve.nexxauth.repository.PaymentRepository;
import com.nexxserve.nexxauth.repository.WebhookDeliveryRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OperationsMetricsTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

    @Test
    void failuresAreCountedByReasonWithoutNamingTenants() {
        OperationsMetrics metrics = new OperationsMetrics(registry);
        metrics.notificationFinished(NotificationStatus.FAILED, NotificationFailureCode.INVALID_RECIPIENT);
        metrics.notificationFinished(NotificationStatus.FAILED, NotificationFailureCode.INVALID_RECIPIENT);
        metrics.notificationFinished(NotificationStatus.DELIVERED, null);
        metrics.webhookAttempt(OperationsMetrics.WebhookOutcome.GAVE_UP);
        metrics.sendRefused();

        assertThat(registry.get("nexxauth.notifications.finished")
                .tags("status", "FAILED", "reason", "INVALID_RECIPIENT").counter().count()).isEqualTo(2);
        assertThat(registry.get("nexxauth.notifications.finished")
                .tags("status", "DELIVERED", "reason", "none").counter().count()).isEqualTo(1);
        assertThat(registry.get("nexxauth.webhooks.attempts").tag("outcome", "gave_up").counter().count())
                .isEqualTo(1);
        assertThat(registry.get("nexxauth.notifications.sends.refused").counter().count()).isEqualTo(1);
    }

    @Test
    void theBacklogIsCountedOffTheScrapePath() {
        Instant now = Instant.parse("2026-12-25T12:00:00Z");
        PaymentRepository payments = mock(PaymentRepository.class);
        WebhookDeliveryRepository webhooks = mock(WebhookDeliveryRepository.class);
        when(payments.countByStatus(PaymentStatus.PENDING)).thenReturn(3L);
        when(payments.oldestCreatedAt(PaymentStatus.PENDING)).thenReturn(now.minusSeconds(900));
        when(payments.countByNeedsReviewTrue()).thenReturn(1L);
        when(webhooks.countByStatus(WebhookStatus.PENDING)).thenReturn(7L);
        BacklogGauges gauges = new BacklogGauges(payments, webhooks, registry, Clock.fixed(now, ZoneOffset.UTC));

        gauges.refresh();

        assertThat(registry.get("nexxauth.payments.pending").gauge().value()).isEqualTo(3);
        assertThat(registry.get("nexxauth.payments.pending.oldest.seconds").gauge().value()).isEqualTo(900);
        assertThat(registry.get("nexxauth.payments.needs_review").gauge().value()).isEqualTo(1);
        assertThat(registry.get("nexxauth.webhooks.queued").gauge().value()).isEqualTo(7);
        assertThat(registry.get("nexxauth.webhooks.queued.oldest.seconds").gauge().value()).isZero();

        // a failed count keeps the last known values
        when(payments.countByStatus(PaymentStatus.PENDING)).thenThrow(new QueryTimeoutException("slow"));
        gauges.refresh();
        assertThat(registry.get("nexxauth.payments.pending").gauge().value()).isEqualTo(3);
    }
}
