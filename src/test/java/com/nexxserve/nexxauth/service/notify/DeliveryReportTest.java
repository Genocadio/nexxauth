package com.nexxserve.nexxauth.service.notify;

import com.nexxserve.nexxauth.entity.NotificationFailureCode;
import com.nexxserve.nexxauth.entity.NotificationStatus;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** nexxnotify's vocabulary becomes nexxauth's own, and nothing else gets through. */
class DeliveryReportTest {

    @Test
    void statusesAreReadInNexxauthTerms() {
        assertThat(DeliveryReport.fromNexxnotify("queued", null)).contains(report(NotificationStatus.SENT, null));
        assertThat(DeliveryReport.fromNexxnotify("Sent", null)).contains(report(NotificationStatus.SENT, null));
        assertThat(DeliveryReport.fromNexxnotify("delivered", "ignored"))
                .contains(report(NotificationStatus.DELIVERED, null));
        assertThat(DeliveryReport.fromNexxnotify("unknown-state", null)).isEmpty();
        assertThat(DeliveryReport.fromNexxnotify(null, null)).isEmpty();
    }

    @Test
    void failuresCarryAProviderNeutralReason() {
        assertThat(DeliveryReport.fromNexxnotify("failed", "invalid_recipient"))
                .contains(report(NotificationStatus.FAILED, NotificationFailureCode.INVALID_RECIPIENT));
        assertThat(DeliveryReport.fromNexxnotify("failed", "blocked"))
                .contains(report(NotificationStatus.FAILED, NotificationFailureCode.BLOCKED));
        assertThat(DeliveryReport.fromNexxnotify("undelivered", "expired"))
                .contains(report(NotificationStatus.FAILED, NotificationFailureCode.EXPIRED));
        // A provider's own code never leaks through.
        assertThat(DeliveryReport.fromNexxnotify("failed", "twilio_30008"))
                .contains(report(NotificationStatus.FAILED, NotificationFailureCode.NOT_DELIVERED));
        assertThat(DeliveryReport.fromNexxnotify("failed", null))
                .contains(report(NotificationStatus.FAILED, NotificationFailureCode.NOT_DELIVERED));
    }

    private static DeliveryReport report(NotificationStatus status, NotificationFailureCode code) {
        return new DeliveryReport(status, code);
    }
}
