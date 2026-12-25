package com.nexxserve.nexxauth.service.notify;

import com.nexxserve.nexxauth.entity.NotificationDelivery;
import com.nexxserve.nexxauth.entity.NotificationStatus;
import com.nexxserve.nexxauth.repository.NotificationDeliveryRepository;
import com.nexxserve.nexxauth.service.scheduling.JobLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Asks nexxnotify about notifications still {@code SENT}, in case a pushed
 * report was lost: on a backoff of 1, 2, 5, 15 and 30 minutes, then hourly and
 * every 3 hours, until the report is final or the tracking window ends. Runs on
 * one instance at a time.
 */
@Component
public class NotificationStatusChecker {

    private static final Logger log = LoggerFactory.getLogger(NotificationStatusChecker.class);
    private static final int BATCH = 100;

    private final NotificationDeliveryRepository repository;
    private final NexxnotifyClient nexxnotify;
    private final NotificationTracker tracker;
    private final DeliveryStatusProperties properties;
    private final JobLock jobLock;

    public NotificationStatusChecker(NotificationDeliveryRepository repository, NexxnotifyClient nexxnotify,
                                     NotificationTracker tracker, DeliveryStatusProperties properties,
                                     JobLock jobLock) {
        this.repository = repository;
        this.nexxnotify = nexxnotify;
        this.tracker = tracker;
        this.properties = properties;
        this.jobLock = jobLock;
    }

    @Scheduled(fixedDelayString = "${app.nexxnotify.delivery-status.check-interval-ms:30000}",
            initialDelayString = "${app.nexxnotify.delivery-status.check-interval-ms:30000}")
    public void checkDueNotifications() {
        if (properties.polling()) {
            jobLock.runExclusively("notification-status-check", Duration.ofMinutes(5),
                    () -> checkDue(Instant.now()));
        }
    }

    /** Checks the notifications due by {@code now}; returns how many were checked. */
    public int checkDue(Instant now) {
        List<NotificationDelivery> due = repository.findByStatusAndNextCheckAtLessThanEqualOrderByNextCheckAtAsc(
                NotificationStatus.SENT, now, PageRequest.of(0, BATCH));
        for (NotificationDelivery delivery : due) {
            check(delivery, now);
        }
        return due.size();
    }

    private void check(NotificationDelivery delivery, Instant now) {
        Optional<DeliveryReport> report;
        try {
            report = nexxnotify.sendStatus(delivery.getSendId(), delivery.getChannel());
        } catch (NotificationSendException unreachable) {
            log.debug("Could not ask nexxnotify about notification {}: {}", delivery.getId(),
                    unreachable.getMessage());
            tracker.checkLater(delivery, now);
            return;
        }
        if (report.isEmpty()) {
            tracker.stopTracking(delivery);
            return;
        }
        tracker.apply(delivery, report.get(), now);
    }
}
