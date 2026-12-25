package com.nexxserve.nexxauth.service.scheduling;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.lang.management.ManagementFactory;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Runs a scheduled job on one instance at a time. Every instance schedules
 * the job, but only the one that takes the job's row in {@code scheduler_locks}
 * runs it; the lock expires by itself after {@code maxHold}, so a crashed
 * instance never blocks the job for long. Jobs must finish within {@code maxHold}.
 */
@Component
public class JobLock {

    private static final Logger log = LoggerFactory.getLogger(JobLock.class);

    private final JdbcTemplate jdbc;
    private final String owner = ManagementFactory.getRuntimeMXBean().getName() + "/" + UUID.randomUUID();

    public JobLock(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Runs {@code job} if no other instance is running it; returns whether it ran. */
    public boolean runExclusively(String name, Duration maxHold, Runnable job) {
        Instant now = Instant.now();
        if (!acquire(name, now, now.plus(maxHold))) {
            log.debug("Job {} is running on another instance; skipped", name);
            return false;
        }
        try {
            job.run();
            return true;
        } finally {
            jdbc.update("UPDATE scheduler_locks SET locked_until = ? WHERE name = ? AND locked_by = ?",
                    Timestamp.from(Instant.now()), name, owner);
        }
    }

    private boolean acquire(String name, Instant now, Instant until) {
        int taken = jdbc.update("UPDATE scheduler_locks SET locked_until = ?, locked_by = ? "
                        + "WHERE name = ? AND locked_until <= ?",
                Timestamp.from(until), owner, name, Timestamp.from(now));
        if (taken == 1) {
            return true;
        }
        try {
            return jdbc.update("INSERT INTO scheduler_locks (name, locked_until, locked_by) VALUES (?, ?, ?)",
                    name, Timestamp.from(until), owner) == 1;
        } catch (DuplicateKeyException held) {
            return false;
        }
    }
}
