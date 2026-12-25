package com.nexxserve.nexxauth.service.maintenance;

import com.nexxserve.nexxauth.repository.NotificationDeliveryRepository;
import com.nexxserve.nexxauth.repository.WebhookDeliveryRepository;
import com.nexxserve.nexxauth.service.scheduling.JobLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * When maintenance runs. Every job runs on one instance at a time
 * ({@link JobLock}), so several instances never purge the same rows at once.
 */
@Component
public class MaintenanceSchedule {

    private static final Logger log = LoggerFactory.getLogger(MaintenanceSchedule.class);

    private final JobLock jobLock;
    private final AbandonedAccountCleanup abandonedAccounts;
    private final ObjectProvider<TokenMaintenanceService> tokenMaintenance;
    private final WebhookDeliveryRepository webhookDeliveries;
    private final NotificationDeliveryRepository notificationDeliveries;
    private final Duration webhookRetention;
    private final Duration notificationRetention;

    public MaintenanceSchedule(JobLock jobLock, AbandonedAccountCleanup abandonedAccounts,
                               ObjectProvider<TokenMaintenanceService> tokenMaintenance,
                               WebhookDeliveryRepository webhookDeliveries,
                               NotificationDeliveryRepository notificationDeliveries,
                               @Value("${app.retention.webhook-deliveries:30d}") Duration webhookRetention,
                               @Value("${app.retention.notification-deliveries:90d}") Duration notificationRetention) {
        this.jobLock = jobLock;
        this.abandonedAccounts = abandonedAccounts;
        this.tokenMaintenance = tokenMaintenance;
        this.webhookDeliveries = webhookDeliveries;
        this.notificationDeliveries = notificationDeliveries;
        this.webhookRetention = webhookRetention;
        this.notificationRetention = notificationRetention;
    }

    @Scheduled(fixedDelay = 600_000, initialDelay = 300_000)
    public void purgeAbandonedAccounts() {
        jobLock.runExclusively("abandoned-accounts", Duration.ofMinutes(5), abandonedAccounts::purge);
    }

    @Scheduled(cron = "0 0 3 * * *")
    public void nightly() {
        jobLock.runExclusively("nightly-maintenance", Duration.ofMinutes(30), () -> {
            tokenMaintenance.ifAvailable(TokenMaintenanceService::cleanupExpiredTokens);
            purgeOldRecords(Instant.now());
        });
    }

    /** Drops finished webhook deliveries and notification records past their retention. */
    public void purgeOldRecords(Instant now) {
        int webhooks = webhookDeliveries.deleteFinishedBefore(now.minus(webhookRetention));
        int notifications = notificationDeliveries.deleteCreatedBefore(now.minus(notificationRetention));
        if (webhooks + notifications > 0) {
            log.info("Retention: removed {} webhook deliveries and {} notification records",
                    webhooks, notifications);
        }
    }
}
