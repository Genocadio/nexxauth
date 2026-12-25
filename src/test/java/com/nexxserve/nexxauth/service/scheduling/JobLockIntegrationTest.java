package com.nexxserve.nexxauth.service.scheduling;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/** A job held by one runner is skipped by every other until it is released. */
@SpringBootTest
class JobLockIntegrationTest {

    @Autowired
    private JobLock jobLock;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Test
    void aHeldJobIsSkippedAndRunsAgainOnceReleased() {
        AtomicBoolean innerRan = new AtomicBoolean();
        boolean outerRan = jobLock.runExclusively("lock-test", Duration.ofMinutes(1),
                () -> innerRan.set(jobLock.runExclusively("lock-test", Duration.ofMinutes(1), () -> { })));
        assertThat(outerRan).isTrue();
        assertThat(innerRan).isFalse();
        assertThat(jobLock.runExclusively("lock-test", Duration.ofMinutes(1), () -> { })).isTrue();
    }

    @Test
    void aLockLeftByACrashedInstanceExpires() {
        jdbc.update("INSERT INTO scheduler_locks (name, locked_until, locked_by) VALUES "
                + "('crashed-job', CURRENT_TIMESTAMP - INTERVAL '1' MINUTE, 'gone')");
        assertThat(jobLock.runExclusively("crashed-job", Duration.ofMinutes(1), () -> { })).isTrue();
    }
}
