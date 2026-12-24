package com.nexxserve.nexxauth.service.maintenance;

import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.repository.PlatformUserRepository;
import com.nexxserve.nexxauth.repository.RefreshTokenRepository;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Removes console accounts that, an hour after signing up, have neither
 * created nor joined a platform and have no open invitation to accept, so
 * unused and squatted sign-ups do not pile up. Accounts that once belonged to
 * a platform are never removed here.
 */
@Service
public class AbandonedAccountCleanup {

    static final Duration GRACE = Duration.ofMinutes(60);

    private final PlatformUserRepository platformUserRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final AuthAuditService audit;

    public AbandonedAccountCleanup(PlatformUserRepository platformUserRepository,
                                   RefreshTokenRepository refreshTokenRepository, AuthAuditService audit) {
        this.platformUserRepository = platformUserRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.audit = audit;
    }

    /** Every 10 minutes; returns how many accounts were removed. */
    @Scheduled(fixedDelay = 600_000, initialDelay = 300_000)
    @Transactional
    public int purge() {
        Instant now = Instant.now();
        List<Long> ids = platformUserRepository.findAbandonedIds(now.minus(GRACE), now);
        if (ids.isEmpty()) {
            return 0;
        }
        refreshTokenRepository.deleteAllForUsers(ids);
        platformUserRepository.deleteAllByIdIn(ids);
        audit.logPersisted(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.PLATFORM_ACCOUNTS_PURGED,
                null, null, null, ids.size() + " account(s) without a platform after " + GRACE.toMinutes() + " min");
        return ids.size();
    }
}
