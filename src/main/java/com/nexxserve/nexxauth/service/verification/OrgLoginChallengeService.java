package com.nexxserve.nexxauth.service.verification;

import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.dto.response.LoginChallenge;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationDelivery;
import com.nexxserve.nexxauth.entity.VerificationPurpose;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Login challenges: the code step that follows a correct password when the
 * organisation requires 2FA, or when an address must be verified at next
 * login. The client holds the sign-in's action token; the code goes to
 * {@code /auth/login/code} and is checked like every other code (hashed row,
 * attempts, expiry, IP lock).
 */
@Service
public class OrgLoginChallengeService {

    private final OrgVerificationCodes codes;
    private final AuthAuditService audit;

    public OrgLoginChallengeService(OrgVerificationCodes codes, AuthAuditService audit) {
        this.codes = codes;
        this.audit = audit;
    }

    /** Sends the code of a login obligation ({@code TWO_FACTOR}, or
     * {@code EMAIL_VERIFICATION} / {@code PHONE_VERIFICATION} forced at next
     * login) and returns the challenge the client answers. Always a numeric code. */
    @Transactional
    public LoginChallenge start(Organisation organisation, OrganisationUser user,
                                VerificationPurpose purpose, VerificationChannel channel) {
        codes.requireNotifier();
        String identifier = OrgVerificationCodes.addressOf(user, channel);
        codes.enforceResendInterval(organisation, purpose, channel, identifier, Instant.now());

        String value = codes.generateOtp();
        var stored = codes.store(organisation, user, purpose, channel, VerificationDelivery.OTP, identifier, value,
                codes.properties().getOtpTtl(), true);
        // Entered back by whoever signed in with the password: from the same IP.
        codes.lockToRequesterIp(stored);
        codes.deliver(organisation, purpose, VerificationDelivery.OTP, channel, identifier, value);
        audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.ORG_VERIFICATION_SENT,
                identifier, organisation.getSlug(), organisation.getId(),
                "login_challenge " + purpose.name() + " " + channel.name());

        return new LoginChallenge(purpose, channel);
    }
}
