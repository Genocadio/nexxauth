package com.nexxserve.nexxauth.security.lockout;

import com.nexxserve.nexxauth.entity.AccountLockout;
import com.nexxserve.nexxauth.repository.AccountLockoutRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Database operations behind {@link AccountLockoutService}. Writes run in
 * their own transaction ({@link Propagation#REQUIRES_NEW}): a failure is
 * recorded right before the sign-in request throws, and that throw rolls back
 * the request's transaction, which would otherwise erase the count.
 */
@Component
public class AccountLockoutStore {

    private final AccountLockoutRepository repository;

    public AccountLockoutStore(AccountLockoutRepository repository) {
        this.repository = repository;
    }

    /** Counts one failure for {@code key}; returns true when the key is locked
     * afterwards. Throws on a concurrent first insert (caller retries). */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean increment(String key, Instant now, int maxFailures, Duration window, Duration lockDuration) {
        AccountLockout row = repository.findForUpdate(key).orElseGet(() -> new AccountLockout(key, now));
        boolean windowOver = !row.getWindowStartedAt().plus(window).isAfter(now);
        if (windowOver && !row.isLockedAt(now)) {
            // Fresh window: the earlier failures are too old to count.
            row.setFailureCount(0);
            row.setWindowStartedAt(now);
            row.setLockedUntil(null);
        }
        row.setFailureCount(row.getFailureCount() + 1);
        if (row.getFailureCount() >= maxFailures && !row.isLockedAt(now)) {
            row.setLockedUntil(now.plus(lockDuration));
        }
        row.setUpdatedAt(now);
        repository.saveAndFlush(row);
        return row.isLockedAt(now);
    }

    @Transactional(readOnly = true)
    public Optional<Instant> lockedUntil(String key, Instant now) {
        return repository.findById(key)
                .filter(row -> row.isLockedAt(now))
                .map(AccountLockout::getLockedUntil);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void clear(String key) {
        repository.deleteByKey(key);
    }
}
