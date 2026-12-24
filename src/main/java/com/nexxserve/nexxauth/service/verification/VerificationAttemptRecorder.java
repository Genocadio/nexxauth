package com.nexxserve.nexxauth.service.verification;

import com.nexxserve.nexxauth.entity.OrganisationVerificationToken;
import com.nexxserve.nexxauth.repository.OrganisationVerificationTokenRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Persists a failed OTP / reset-code / magic-link attempt.
 *
 * <p>Every caller records the failure and then throws, which rolls back the
 * surrounding request transaction. Written in that transaction, the counter
 * would be rolled back with it and {@code app.verification.max-attempts} would
 * never trigger, leaving codes open to unlimited guessing. So the counter runs
 * in its own transaction ({@link Propagation#REQUIRES_NEW}), the same pattern
 * used for audit rows and refresh-token family revocation.
 */
@Component
public class VerificationAttemptRecorder {

    private final OrganisationVerificationTokenRepository tokenRepository;
    private final VerificationProperties properties;

    public VerificationAttemptRecorder(OrganisationVerificationTokenRepository tokenRepository,
                                       VerificationProperties properties) {
        this.tokenRepository = tokenRepository;
        this.properties = properties;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(OrganisationVerificationToken token, Instant now) {
        tokenRepository.recordFailedAttempt(token.getId(), properties.getMaxAttempts(), now);
    }
}
