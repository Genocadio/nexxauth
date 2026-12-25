package com.nexxserve.nexxauth.service.payment;

import com.nexxserve.nexxauth.entity.Payment;
import com.nexxserve.nexxauth.entity.PaymentEventSource;
import com.nexxserve.nexxauth.entity.PaymentStatus;
import com.nexxserve.nexxauth.repository.PaymentRepository;
import com.nexxserve.nexxauth.service.scheduling.JobLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Settles pending payments by asking their provider, so a payment finishes
 * even when the provider never calls back (or the callback is lost). Each
 * payment is checked on a backoff schedule; one still pending after
 * {@code app.nexxpay.pending-timeout} expires.
 *
 * <p>Runs on one instance at a time ({@link JobLock}); even if two answers
 * for a payment race, only one is stored.
 */
@Component
public class PaymentStatusChecker {

    private static final Logger log = LoggerFactory.getLogger(PaymentStatusChecker.class);
    private static final int BATCH = 50;

    private final PaymentRepository payments;
    private final PaymentGateway gateway;
    private final OrganisationPaymentMethodService methods;
    private final PaymentTracker tracker;
    private final NexxpayProperties properties;
    private final JobLock jobLock;

    public PaymentStatusChecker(PaymentRepository payments, PaymentGateway gateway,
                                OrganisationPaymentMethodService methods, PaymentTracker tracker,
                                NexxpayProperties properties, JobLock jobLock) {
        this.jobLock = jobLock;
        this.payments = payments;
        this.gateway = gateway;
        this.methods = methods;
        this.tracker = tracker;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${app.nexxpay.status-check-interval-ms:10000}",
            initialDelayString = "${app.nexxpay.status-check-interval-ms:10000}")
    public void checkDuePayments() {
        if (properties.enabled()) {
            jobLock.runExclusively("payment-status-check", Duration.ofMinutes(10), () -> checkDue(Instant.now()));
        }
    }

    /** Checks the payments due by {@code now}; returns how many were looked at. */
    public int checkDue(Instant now) {
        List<Payment> due = payments.findByStatusAndNextCheckAtLessThanEqualOrderByNextCheckAtAsc(
                PaymentStatus.PENDING, now, PageRequest.of(0, BATCH));
        due.forEach(payment -> check(payment, now));
        return due.size();
    }

    private void check(Payment payment, Instant now) {
        ProviderResult result = ask(payment);
        if (result != null && result.status().isFinal()) {
            tracker.apply(payment, result, PaymentEventSource.STATUS_CHECK, now);
        } else if (payment.getCreatedAt().plus(properties.pendingTimeout()).isBefore(now)) {
            tracker.expire(payment, now);
        } else if (result != null) {
            tracker.apply(payment, result, PaymentEventSource.STATUS_CHECK, now);
        } else {
            tracker.checkLater(payment, now);
        }
    }

    /** The provider's answer, or null when it could not be asked (tried again later). */
    private ProviderResult ask(Payment payment) {
        try {
            return gateway.check(payment, methods.credentialsFor(payment));
        } catch (RuntimeException e) {
            log.warn("Status check of payment {} failed: {}", payment.getId(), e.getMessage());
            return null;
        }
    }
}
