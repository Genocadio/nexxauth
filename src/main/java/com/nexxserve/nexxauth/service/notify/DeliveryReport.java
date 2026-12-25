package com.nexxserve.nexxauth.service.notify;

import com.nexxserve.nexxauth.entity.NotificationFailureCode;
import com.nexxserve.nexxauth.entity.NotificationStatus;

import java.util.Optional;

/**
 * What nexxnotify reports about one send, in nexxauth's own terms: a status
 * and, for a failure, a provider-neutral reason. Provider wording never gets
 * past this point.
 */
public record DeliveryReport(NotificationStatus status, NotificationFailureCode failureCode) {

    public DeliveryReport {
        if (status == NotificationStatus.FAILED && failureCode == null) {
            failureCode = NotificationFailureCode.NOT_DELIVERED;
        }
        if (status != NotificationStatus.FAILED) {
            failureCode = null;
        }
    }

    public boolean isFinal() {
        return status != NotificationStatus.SENT;
    }

    /**
     * Reads nexxnotify's vocabulary: {@code queued} and {@code sent} are still
     * on their way, {@code delivered} and {@code failed} are final, with
     * {@code error_code} one of {@code invalid_recipient}, {@code blocked},
     * {@code expired} or anything else (undeliverable). Unknown statuses are
     * ignored.
     */
    public static Optional<DeliveryReport> fromNexxnotify(String status, String errorCode) {
        if (status == null) {
            return Optional.empty();
        }
        return switch (status.trim().toLowerCase()) {
            case "queued", "accepted", "sent" -> Optional.of(new DeliveryReport(NotificationStatus.SENT, null));
            case "delivered" -> Optional.of(new DeliveryReport(NotificationStatus.DELIVERED, null));
            case "failed", "undelivered", "bounced", "rejected" ->
                    Optional.of(new DeliveryReport(NotificationStatus.FAILED, failureOf(errorCode)));
            default -> Optional.empty();
        };
    }

    private static NotificationFailureCode failureOf(String errorCode) {
        if (errorCode == null) {
            return NotificationFailureCode.NOT_DELIVERED;
        }
        return switch (errorCode.trim().toLowerCase()) {
            case "invalid_recipient" -> NotificationFailureCode.INVALID_RECIPIENT;
            case "blocked" -> NotificationFailureCode.BLOCKED;
            case "expired" -> NotificationFailureCode.EXPIRED;
            default -> NotificationFailureCode.NOT_DELIVERED;
        };
    }
}
