package com.nexxserve.nexxauth.service.payment;

import com.nexxserve.nexxauth.entity.Payment;
import com.nexxserve.nexxauth.entity.PaymentEvent;
import com.nexxserve.nexxauth.entity.PaymentEventSource;
import com.nexxserve.nexxauth.entity.PaymentFailureCode;
import com.nexxserve.nexxauth.entity.PaymentStatus;
import com.nexxserve.nexxauth.repository.PaymentEventRepository;
import com.nexxserve.nexxauth.repository.PaymentRepository;
import com.nexxserve.nexxauth.service.webhook.WebhookOutbox;
import com.nexxserve.nexxauth.exception.ConflictException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * The only writer of a payment's status. Every status a payment reaches is
 * stored with an event saying why and, in the same transaction, a webhook for
 * the tenant; a final status is never changed again. Two answers for the same
 * payment (a callback and a status check) cannot both apply: the payment's
 * version rejects the later one. A success reported after the payment ended is
 * not lost: the payment is flagged {@code needsReview}.
 */
@Component
public class PaymentTracker {

    private static final Logger log = LoggerFactory.getLogger(PaymentTracker.class);
    /** When a payment the provider never answered for is first checked. */
    static final Duration FIRST_CHECK = Duration.ofSeconds(30);
    private static final long MAX_CHECK_DELAY_SECONDS = 60;

    private final PaymentRepository payments;
    private final PaymentEventRepository events;
    private final TransactionTemplate transactions;
    private final WebhookOutbox webhooks;

    public PaymentTracker(PaymentRepository payments, PaymentEventRepository events,
                          PlatformTransactionManager transactionManager, WebhookOutbox webhooks) {
        this.payments = payments;
        this.events = events;
        this.transactions = new TransactionTemplate(transactionManager);
        this.webhooks = webhooks;
    }

    /** Stores a new pending payment and its first event, before any provider is asked. */
    public Payment open(Payment payment, Instant now) {
        payment.setStatus(PaymentStatus.PENDING);
        payment.setNextCheckAt(now.plus(FIRST_CHECK));
        return transactions.execute(status -> {
            Payment saved = payments.saveAndFlush(payment);
            events.save(new PaymentEvent(saved, PaymentEventSource.API, "Payment requested"));
            return saved;
        });
    }

    /**
     * Records a provider's answer. A pending answer only schedules the next
     * status check; a final one settles the payment.
     *
     * @return the payment as now stored (another writer's version if it settled first)
     */
    public Payment apply(Payment payment, ProviderResult result, PaymentEventSource source, Instant now) {
        if (result.providerReference() != null && !payment.getStatus().isFinal()) {
            payment.setProviderReference(result.providerReference());
        }
        if (result.status() == PaymentStatus.PENDING) {
            return payment.getStatus().isFinal() ? payment : checkLater(payment, now);
        }
        return settle(payment, result.status(), result.failureCode(), source, now);
    }

    /** Ends a payment that stayed pending past its timeout. */
    public Payment expire(Payment payment, Instant now) {
        return settle(payment, PaymentStatus.EXPIRED, PaymentFailureCode.EXPIRED, PaymentEventSource.SYSTEM, now);
    }

    /** Schedules the next status check, backing off from 5 seconds to a minute. */
    public Payment checkLater(Payment payment, Instant now) {
        int attempts = payment.getCheckAttempts();
        long delay = Math.min(MAX_CHECK_DELAY_SECONDS, 5L << Math.min(attempts, 4));
        payment.setCheckAttempts(attempts + 1);
        payment.setNextCheckAt(now.plusSeconds(delay));
        try {
            return payments.save(payment);
        } catch (ObjectOptimisticLockingFailureException concurrent) {
            return stored(payment, concurrent);
        }
    }

    private Payment settle(Payment payment, PaymentStatus status, PaymentFailureCode code,
                           PaymentEventSource source, Instant now) {
        if (payment.getStatus().isFinal()) {
            return lateAnswer(payment, status, source);
        }
        payment.setStatus(status);
        payment.setFailureCode(code);
        payment.setFailureReason(code == null ? null : code.message());
        payment.setCompletedAt(now);
        payment.setNextCheckAt(null);
        try {
            return transactions.execute(tx -> {
                Payment stored = payments.save(payment);
                events.save(new PaymentEvent(stored, source, stored.getFailureReason()));
                notifyTenant(stored, "PAYMENT_" + stored.getStatus().name());
                return stored;
            });
        } catch (ObjectOptimisticLockingFailureException concurrent) {
            return lateAnswer(stored(payment, concurrent), status, source);
        }
    }

    /**
     * An answer for a payment that has already ended. Only a success matters:
     * money may have moved for a payment the tenant was told failed or expired.
     */
    private Payment lateAnswer(Payment payment, PaymentStatus reported, PaymentEventSource source) {
        if (reported != PaymentStatus.SUCCEEDED || payment.getStatus() == PaymentStatus.SUCCEEDED
                || payment.isNeedsReview()) {
            return payment;
        }
        log.warn("Payment {} was reported collected after it ended as {}; flagged for review",
                payment.getId(), payment.getStatus());
        payment.setNeedsReview(true);
        try {
            return transactions.execute(tx -> {
                Payment stored = payments.save(payment);
                events.save(new PaymentEvent(stored, PaymentStatus.SUCCEEDED, null, source,
                        "Collected after the payment had ended as " + stored.getStatus()
                                + ": refund or reconcile it"));
                notifyTenant(stored, "PAYMENT_NEEDS_REVIEW");
                return stored;
            });
        } catch (ObjectOptimisticLockingFailureException concurrent) {
            return lateAnswer(stored(payment, concurrent), reported, source);
        }
    }

    /**
     * Clears the review flag once the tenant has refunded or reconciled the
     * payment; the note goes into its history and a {@code PAYMENT_REVIEWED}
     * webhook is queued.
     */
    public Payment resolveReview(Payment payment, String note, String reviewedBy) {
        payment.setNeedsReview(false);
        try {
            return transactions.execute(tx -> {
                Payment stored = payments.save(payment);
                events.save(new PaymentEvent(stored, PaymentEventSource.API,
                        "Review resolved by " + reviewedBy + ": " + note));
                notifyTenant(stored, "PAYMENT_REVIEWED");
                return stored;
            });
        } catch (ObjectOptimisticLockingFailureException concurrent) {
            throw new ConflictException("The payment changed meanwhile; read it again and retry");
        }
    }

    /** The payment as another writer, which got there first, stored it. */
    private Payment stored(Payment payment, ObjectOptimisticLockingFailureException concurrent) {
        log.info("Payment {} was updated concurrently; keeping the stored answer", payment.getId());
        return payments.findById(payment.getId()).orElseThrow(() -> concurrent);
    }

    /** Queues the tenant's webhook; called inside the transaction that records the change. */
    private void notifyTenant(Payment payment, String event) {
        Map<String, Object> data = new HashMap<>();
        data.put("paymentId", payment.getId());
        data.put("orgId", payment.getOrganisation().getId());
        data.put("status", payment.getStatus().name());
        data.put("needsReview", payment.isNeedsReview());
        data.put("method", payment.getMethod().name());
        data.put("amount", payment.getAmountMinor());
        data.put("currency", payment.getCurrency());
        data.put("reference", payment.getReference());
        data.put("failureCode", payment.getFailureCode() == null ? null : payment.getFailureCode().name());
        data.put("failureReason", payment.getFailureReason());
        webhooks.paymentEvent(payment.getOrganisation(), payment.getId(), event, payment.getStatus().name(), data);
    }
}
