package com.nexxserve.nexxauth.service.notify;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Sends may never take more than half of the database pool. */
class NotificationCapacityCheckTest {

    @Test
    void theDefaultsLeaveMostOfThePoolFree() {
        assertThatCode(() -> NotificationCapacityCheck.check(8, 20)).doesNotThrowAnyException();
        assertThatCode(() -> NotificationCapacityCheck.check(5, 10)).doesNotThrowAnyException();
    }

    @Test
    void tooManySendsForThePoolStopsStartUp() {
        assertThatThrownBy(() -> NotificationCapacityCheck.check(8, 10))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DB_POOL_SIZE");
        assertThatThrownBy(() -> NotificationCapacityCheck.check(0, 20)).isInstanceOf(IllegalStateException.class);
    }
}
