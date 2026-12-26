package com.nexxserve.nexxauth.security.lockout;

import com.nexxserve.nexxauth.repository.AccountLockoutRepository;
import com.nexxserve.nexxauth.util.Emails;
import com.nexxserve.nexxauth.util.Phones;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

/**
 * Per-account brute-force protection. After {@link #MAX_FAILURES} failed
 * sign-in attempts within {@link #WINDOW}, the key is locked for
 * {@link #LOCK_DURATION}. This complements the per-IP rate limiter: a
 * distributed attack from many IPs against one account is still caught.
 *
 * <p>Two kinds of key are counted:
 * <ul>
 *   <li>the identifier as typed, canonicalised the way the user lookup
 *       normalises it ({@link #identifierKey}), so re-spelling an email or
 *       phone number does not buy a fresh budget;</li>
 *   <li>the account itself ({@link #userKey}), so switching between username,
 *       email and phone of one account shares one budget.</li>
 * </ul>
 *
 * <p>Counters live in the database ({@code account_lockouts}), so they survive
 * restarts and are shared by every instance. Idle rows are removed by the
 * nightly maintenance job.
 */
@Component
public class AccountLockoutService {

    /** Number of failures before lockout. */
    static final int MAX_FAILURES = 10;

    /** Window in which failures are counted. */
    static final Duration WINDOW = Duration.ofMinutes(15);

    /** How long a key stays locked. */
    static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    private final AccountLockoutStore store;
    private final AccountLockoutRepository repository;

    public AccountLockoutService(AccountLockoutStore store, AccountLockoutRepository repository) {
        this.store = store;
        this.repository = repository;
    }

    /** Record a failed attempt for an identifier. Returns true if it is now locked. */
    public boolean recordFailure(Long orgId, String identifier) {
        return increment(identifierKey(orgId, identifier));
    }

    /** Record a failed attempt against the account itself (whatever
     * identifier was used to address it). */
    public boolean recordUserFailure(Long orgId, Long userId) {
        return increment(userKey(orgId, userId));
    }

    public boolean isLocked(Long orgId, String identifier) {
        return store.lockedUntil(identifierKey(orgId, identifier), Instant.now()).isPresent();
    }

    /** True when the account itself is locked, however it is addressed. */
    public boolean isUserLocked(Long orgId, Long userId) {
        return store.lockedUntil(userKey(orgId, userId), Instant.now()).isPresent();
    }

    /** Clears the identifier counter (after a successful sign-in). */
    public void clearFailures(Long orgId, String identifier) {
        store.clear(identifierKey(orgId, identifier));
    }

    /** Clears the account-level counter (after a successful sign-in). */
    public void clearUserFailures(Long orgId, Long userId) {
        store.clear(userKey(orgId, userId));
    }

    // --- platform (console) accounts: same limits, own key space -------------

    /** True when the platform account is locked after repeated bad passwords. */
    public boolean isPlatformUserLocked(Long platformUserId) {
        return store.lockedUntil(platformKey(platformUserId), Instant.now()).isPresent();
    }

    /** Records a bad password for a platform account; true when it is now locked. */
    public boolean recordPlatformUserFailure(Long platformUserId) {
        return increment(platformKey(platformUserId));
    }

    public void clearPlatformUserFailures(Long platformUserId) {
        store.clear(platformKey(platformUserId));
    }

    // --- system owners: same limits, own key space ---------------------------

    public boolean isSystemOwnerLocked(Long ownerId) {
        return store.lockedUntil(systemOwnerKey(ownerId), Instant.now()).isPresent();
    }

    public boolean recordSystemOwnerFailure(Long ownerId) {
        return increment(systemOwnerKey(ownerId));
    }

    public void clearSystemOwnerFailures(Long ownerId) {
        store.clear(systemOwnerKey(ownerId));
    }

    static String systemOwnerKey(Long ownerId) {
        return "s:" + ownerId;
    }

    static String platformKey(Long platformUserId) {
        return "p:" + platformUserId;
    }

    /** Remaining lockout seconds for display to the user. Returns 0 if not locked. */
    public long remainingLockoutSeconds(Long orgId, String identifier) {
        Instant now = Instant.now();
        return store.lockedUntil(identifierKey(orgId, identifier), now)
                .map(until -> Math.max(0, Duration.between(now, until).toSeconds()))
                .orElse(0L);
    }

    /** Removes counters idle for longer than both the window and the lock. */
    public int purgeIdle(Instant now) {
        Duration idle = WINDOW.compareTo(LOCK_DURATION) > 0 ? WINDOW : LOCK_DURATION;
        return repository.deleteIdleBefore(now.minus(idle));
    }

    private boolean increment(String key) {
        try {
            return store.increment(key, Instant.now(), MAX_FAILURES, WINDOW, LOCK_DURATION);
        } catch (DataIntegrityViolationException concurrentFirstInsert) {
            // Another request created the row at the same moment; it exists
            // now, so the retry takes the row lock and counts normally.
            return store.increment(key, Instant.now(), MAX_FAILURES, WINDOW, LOCK_DURATION);
        }
    }

    /**
     * Bucket key for an identifier, canonicalised the same way the user lookup
     * normalises it. Without this, {@code Foo@x.com}, {@code foo@X.com} and
     * {@code " foo@x.com"} (or {@code +250 788-123} vs {@code +250788123}) all
     * reach the same account but each got a fresh failure budget. Merging case
     * variants of a username can only make the lockout stricter, never weaker.
     */
    static String identifierKey(Long orgId, String identifier) {
        return orgId + ":i:" + truncate(canonical(identifier));
    }

    static String userKey(Long orgId, Long userId) {
        return orgId + ":u:" + userId;
    }

    static String canonical(String identifier) {
        if (identifier == null) {
            return "";
        }
        String trimmed = identifier.trim();
        if (Emails.looksLikeEmail(trimmed)) {
            return Emails.normalize(trimmed);
        }
        if (Phones.looksLikePhone(trimmed)) {
            return Phones.normalize(trimmed);
        }
        return trimmed.toLowerCase(Locale.ROOT);
    }

    /** Keeps the key inside the column (identifiers are attacker-supplied). */
    private static String truncate(String value) {
        return value.length() > 360 ? value.substring(0, 360) : value;
    }
}
