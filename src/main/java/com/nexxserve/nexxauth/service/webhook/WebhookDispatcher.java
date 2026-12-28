package com.nexxserve.nexxauth.service.webhook;

import com.nexxserve.nexxauth.service.monitoring.OperationsMetrics;
import com.nexxserve.nexxauth.entity.WebhookDelivery;
import com.nexxserve.nexxauth.entity.WebhookStatus;
import com.nexxserve.nexxauth.repository.WebhookDeliveryRepository;
import com.nexxserve.nexxauth.service.scheduling.JobLock;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

/**
 * Sends queued webhooks and retries failures on a backoff of 30 s, 2 m, 10 m,
 * 30 m, 1 h, 3 h, 6 h and 12 h (nine attempts over about a day), then gives
 * up and marks the delivery FAILED. Runs on one instance at a time.
 *
 * <p>Organisations are served in parallel, each in order; once a receiver
 * fails, its remaining deliveries wait for the next round, so one slow or
 * dead receiver costs every other tenant nothing.
 */
@Component
public class WebhookDispatcher {

    private static final Logger log = LoggerFactory.getLogger(WebhookDispatcher.class);
    private static final int BATCH = 200;
    private static final int PARALLEL_RECEIVERS = 8;
    /** No new attempt starts after this, well within the 10-minute lock, so rounds never overlap. */
    private static final Duration ROUND_BUDGET = Duration.ofMinutes(5);
    static final List<Duration> RETRY_DELAYS = List.of(Duration.ofSeconds(30), Duration.ofMinutes(2),
            Duration.ofMinutes(10), Duration.ofMinutes(30), Duration.ofHours(1), Duration.ofHours(3),
            Duration.ofHours(6), Duration.ofHours(12));
    public static final int MAX_ATTEMPTS = RETRY_DELAYS.size() + 1;

    private final WebhookDeliveryRepository repository;
    private final WebhookSender sender;
    private final JobLock jobLock;
    private final OperationsMetrics metrics;
    private final WebhookEndpointHealth endpointHealth;
    private final ExecutorService workers = Executors.newFixedThreadPool(PARALLEL_RECEIVERS,
            Thread.ofPlatform().name("webhook-sender-", 0).daemon().factory());

    public WebhookDispatcher(WebhookDeliveryRepository repository, WebhookSender sender, JobLock jobLock,
                             OperationsMetrics metrics, WebhookEndpointHealth endpointHealth) {
        this.endpointHealth = endpointHealth;
        this.repository = repository;
        this.sender = sender;
        this.jobLock = jobLock;
        this.metrics = metrics;
    }

    @PreDestroy
    void stop() {
        workers.shutdown();
    }

    @Scheduled(fixedDelayString = "${app.webhooks.dispatch-interval-ms:2000}",
            initialDelayString = "${app.webhooks.dispatch-interval-ms:2000}")
    public void dispatchDue() {
        jobLock.runExclusively("webhook-dispatch", Duration.ofMinutes(10), () -> dispatch(Instant.now()));
    }

    /** Attempts the deliveries due by {@code now}; returns how many were attempted. */
    public int dispatch(Instant now) {
        List<WebhookDelivery> due = repository.findByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAtAsc(
                WebhookStatus.PENDING, now, PageRequest.of(0, BATCH));
        Instant deadline = Instant.now().plus(ROUND_BUDGET);
        // One round per receiver: a slow or failing endpoint holds up only its own events.
        Map<String, List<WebhookDelivery>> byReceiver = due.stream().collect(Collectors.groupingBy(
                WebhookDispatcher::receiverOf, LinkedHashMap::new, Collectors.toList()));
        List<Future<?>> rounds = byReceiver.values().stream()
                .<Future<?>>map(deliveries -> workers.submit(() -> attemptInOrder(deliveries, now, deadline)))
                .toList();
        for (Future<?> round : rounds) {
            await(round);
        }
        return due.size();
    }

    private static String receiverOf(WebhookDelivery delivery) {
        return delivery.getEndpoint() != null ? "endpoint:" + delivery.getEndpoint().getId()
                : "organisation:" + delivery.getOrganisation().getId();
    }

    /** One receiver's deliveries, oldest first, until one fails or the round runs out of time. */
    private void attemptInOrder(List<WebhookDelivery> deliveries, Instant now, Instant deadline) {
        for (WebhookDelivery delivery : deliveries) {
            if (Instant.now().isAfter(deadline) || !attempt(delivery, now)) {
                return;
            }
        }
    }

    private static void await(Future<?> round) {
        try {
            round.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            log.warn("A webhook round failed: {}", e.getCause().getMessage(), e.getCause());
        }
    }

    /** One attempt, recorded; returns whether the receiver accepted it. */
    private boolean attempt(WebhookDelivery delivery, Instant now) {
        int attempt = delivery.getAttempts() + 1;
        String error = sender.send(delivery, attempt);
        delivery.setAttempts(attempt);
        delivery.setLastAttemptAt(now);
        delivery.setLastError(error);
        if (error == null) {
            delivery.setStatus(WebhookStatus.DELIVERED);
            delivery.setDeliveredAt(now);
            delivery.setNextAttemptAt(null);
            metrics.webhookAttempt(OperationsMetrics.WebhookOutcome.DELIVERED);
        } else if (attempt >= MAX_ATTEMPTS) {
            log.warn("Webhook {} ({}) for org {} failed after {} attempts: {}", delivery.getEventId(),
                    delivery.getEvent(), delivery.getOrganisation().getId(), attempt, error);
            delivery.setStatus(WebhookStatus.FAILED);
            delivery.setNextAttemptAt(null);
            metrics.webhookAttempt(OperationsMetrics.WebhookOutcome.GAVE_UP);
        } else {
            delivery.setNextAttemptAt(now.plus(RETRY_DELAYS.get(attempt - 1)));
            metrics.webhookAttempt(OperationsMetrics.WebhookOutcome.RETRYING);
        }
        try {
            repository.save(delivery);
        } catch (ObjectOptimisticLockingFailureException changed) {
            log.info("Webhook {} changed while being sent; keeping the newer state", delivery.getEventId());
        }
        // Only a real attempt counts: not one skipped because its endpoint was off or removed.
        if (delivery.getEndpoint() != null && delivery.getEndpoint().isEnabled()) {
            try {
                endpointHealth.record(delivery.getEndpoint().getId(), error == null, now);
            } catch (RuntimeException e) {
                log.warn("Could not record the health of webhook endpoint {}: {}", delivery.getEndpoint().getId(),
                        e.getMessage());
            }
        }
        return error == null;
    }
}
