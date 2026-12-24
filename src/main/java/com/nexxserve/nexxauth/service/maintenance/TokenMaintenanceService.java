package com.nexxserve.nexxauth.service.maintenance;

import com.nexxserve.nexxauth.security.lockout.AccountLockoutService;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import com.nexxserve.nexxauth.service.orgauth.OrganisationRefreshTokenService;
import com.nexxserve.nexxauth.service.orguser.OrganisationUserDeletionService;
import com.nexxserve.nexxauth.service.platform.RefreshTokenService;
import com.nexxserve.nexxauth.repository.OrganisationVerificationTokenRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Nightly maintenance for the rotating refresh-token tables. The scheduled job
 * lives here instead of on the token services so it can be switched off on all
 * but one instance of a multi-instance deployment
 * ({@code app.maintenance.token-cleanup-enabled=false}); the deletes are
 * idempotent, so running it on more than one instance is harmless, just
 * wasteful.
 */
@Component
@ConditionalOnProperty(name = "app.maintenance.token-cleanup-enabled", havingValue = "true", matchIfMissing = true)
public class TokenMaintenanceService {

    private static final Logger log = LoggerFactory.getLogger(TokenMaintenanceService.class);

    private final RefreshTokenService refreshTokenService;
    private final OrganisationRefreshTokenService organisationRefreshTokenService;
    private final OrganisationVerificationTokenRepository verificationTokenRepository;
    private final OrganisationUserDeletionService userDeletionService;
    private final AccountLockoutService accountLockout;

    public TokenMaintenanceService(RefreshTokenService refreshTokenService,
                                   OrganisationRefreshTokenService organisationRefreshTokenService,
                                   OrganisationVerificationTokenRepository verificationTokenRepository,
                                   OrganisationUserDeletionService userDeletionService,
                                   AccountLockoutService accountLockout) {
        this.accountLockout = accountLockout;
        this.refreshTokenService = refreshTokenService;
        this.organisationRefreshTokenService = organisationRefreshTokenService;
        this.verificationTokenRepository = verificationTokenRepository;
        this.userDeletionService = userDeletionService;
    }

    /** Expired/revoked/evicted refresh tokens and expired verification
     * values are purged daily at 03:00. Soft-deleted accounts older than
     * 30 days are permanently purged. */
    @Scheduled(cron = "0 0 3 * * *")
    public void cleanupExpiredTokens() {
        try {
            refreshTokenService.cleanupExpired();
            organisationRefreshTokenService.cleanupExpired();
            verificationTokenRepository.deleteExpired(Instant.now());
            accountLockout.purgeIdle(Instant.now());
            userDeletionService.purgeExpiredSoftDeletedUsers(Instant.now().minus(30, ChronoUnit.DAYS));
        } catch (RuntimeException e) {
            log.warn("Maintenance cleanup failed (will retry tomorrow)", e);
        }
    }
}
