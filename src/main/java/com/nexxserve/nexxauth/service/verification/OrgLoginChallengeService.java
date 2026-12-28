package com.nexxserve.nexxauth.service.verification;

import java.util.Optional;
import com.nexxserve.nexxauth.service.orgauth.OrgStepEvents;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.dto.response.LoginChallenge;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.OrganisationUserEmail;
import com.nexxserve.nexxauth.entity.OrganisationUserPhone;
import com.nexxserve.nexxauth.entity.OrganisationVerificationToken;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationDelivery;
import com.nexxserve.nexxauth.entity.VerificationPurpose;
import com.nexxserve.nexxauth.exception.InvalidCredentialsException;
import com.nexxserve.nexxauth.repository.OrganisationRepository;
import com.nexxserve.nexxauth.repository.OrganisationUserRepository;
import com.nexxserve.nexxauth.repository.OrganisationVerificationTokenRepository;
import com.nexxserve.nexxauth.security.jwt.TokenKeys;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;

/**
 * Login challenges: the code step that follows a correct password when the
 * organisation requires 2FA, or when an address must be verified at next
 * login. The challenge token handed to the client is a short-lived HMAC JWT
 * naming the pending login; the code itself is checked against the hashed
 * verification-token row, so attempts and expiry work as for every other code.
 */
@Service
public class OrgLoginChallengeService {

    private static final String CLAIM_ORG_ID = "orgId";
    private static final String CLAIM_CHANNEL = "channel";
    private static final String CLAIM_PURPOSE = "purpose";
    private static final String CLAIM_IDENTIFIER = "identifier";

    private final OrgVerificationCodes codes;
    private final OrganisationRepository organisationRepository;
    private final OrganisationUserRepository userRepository;
    private final OrganisationVerificationTokenRepository tokenRepository;
    private final TokenKeys tokenKeys;
    private final AuthAuditService audit;

    private final OrgStepEvents stepEvents;

    public OrgLoginChallengeService(OrgVerificationCodes codes, OrganisationRepository organisationRepository,
                                    OrganisationUserRepository userRepository,
                                    OrganisationVerificationTokenRepository tokenRepository,
                                    TokenKeys tokenKeys, AuthAuditService audit, OrgStepEvents stepEvents) {
        this.stepEvents = stepEvents;
        this.codes = codes;
        this.organisationRepository = organisationRepository;
        this.userRepository = userRepository;
        this.tokenRepository = tokenRepository;
        this.tokenKeys = tokenKeys;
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

        Duration ttl = codes.properties().getChallengeTtl();
        String rawToken = sign(organisation, user, purpose, channel, identifier, ttl);
        return new LoginChallenge(rawToken, purpose, channel, VerificationDelivery.OTP, ttl.toSeconds());
    }

    /** Checks the code of a pending challenge and consumes it. Returns the
     * user being signed in and the purpose just satisfied. */
    @Transactional
    public ResolvedChallenge resolve(String rawChallenge, String code) {
        Claims claims = parse(rawChallenge);
        Number orgId = claims.get(CLAIM_ORG_ID, Number.class);
        Organisation organisation = (orgId == null ? Optional.<Organisation>empty()
                : organisationRepository.findById(orgId.longValue()))
                .orElseThrow(InvalidCredentialsException::new);
        VerificationPurpose purpose = VerificationPurpose.valueOf(claims.get(CLAIM_PURPOSE, String.class));
        VerificationChannel channel = VerificationChannel.valueOf(claims.get(CLAIM_CHANNEL, String.class));
        Long userId = Long.valueOf(claims.getSubject());
        String identifier = claims.get(CLAIM_IDENTIFIER, String.class);

        Instant now = Instant.now();
        OrganisationVerificationToken token = tokenRepository.findActive(organisation.getId(),
                        purpose, channel, identifier, now)
                .orElseThrow(() -> {
                    audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, AuthAuditService.ORG_LOGIN_FAILURE,
                            identifier, organisation.getSlug(), organisation.getId(), purpose + "_no_token");
                    return new InvalidCredentialsException();
                });
        codes.requireBinding(organisation, token, null);
        if (!OrgVerificationCodes.matches(code.trim(), token)) {
            audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, AuthAuditService.ORG_LOGIN_FAILURE,
                    identifier, organisation.getSlug(), organisation.getId(), purpose + "_invalid");
            codes.recordFailure(token, now);
            throw new InvalidCredentialsException();
        }
        OrganisationUser user = userRepository.findById(userId)
                .orElseThrow(InvalidCredentialsException::new);
        if (!user.getOrganisation().getId().equals(organisation.getId())) {
            throw new InvalidCredentialsException();
        }
        token.setConsumedAt(now);
        tokenRepository.save(token);
        return new ResolvedChallenge(user, purpose, channel, identifier);
    }

    /** Marks the primary address verified after an address challenge and
     * clears the matching "verify at next login" flag. */
    @Transactional
    public void completeVerification(OrganisationUser user, VerificationPurpose purpose, Instant now) {
        OrgStepEvents.Snapshot steps = OrgStepEvents.before(user);
        if (purpose == VerificationPurpose.EMAIL_VERIFICATION) {
            user.getEmails().stream().filter(OrganisationUserEmail::isPrimary).findFirst()
                    .ifPresent(e -> e.setVerifiedAt(now));
            if (user.getEmailVerifiedAt() == null && !user.getEmails().isEmpty()) {
                user.getEmails().iterator().next().setVerifiedAt(now);
            }
            user.setRequireEmailVerificationAtNextLogin(false);
        } else if (purpose == VerificationPurpose.PHONE_VERIFICATION) {
            user.getPhones().stream().filter(OrganisationUserPhone::isPrimary).findFirst()
                    .ifPresent(p -> p.setVerifiedAt(now));
            if (user.getPhoneVerifiedAt() == null && !user.getPhones().isEmpty()) {
                user.getPhones().iterator().next().setVerifiedAt(now);
            }
            user.setRequirePhoneVerificationAtNextLogin(false);
        }
        stepEvents.after(user, steps);
        user.bumpDataHash();
        userRepository.save(user);
    }

    public record ResolvedChallenge(OrganisationUser user, VerificationPurpose purpose,
                             VerificationChannel channel, String identifier) {
    }

    private String sign(Organisation organisation, OrganisationUser user, VerificationPurpose purpose,
                        VerificationChannel channel, String identifier, Duration ttl) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(String.valueOf(user.getId()))
                .claim(CLAIM_ORG_ID, organisation.getId())
                .claim(CLAIM_CHANNEL, channel.name())
                .claim(CLAIM_PURPOSE, purpose.name())
                .claim(CLAIM_IDENTIFIER, identifier)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(ttl)))
                .signWith(tokenKeys.loginChallengeKey())
                .compact();
    }

    private Claims parse(String raw) {
        try {
            return Jwts.parser().verifyWith(tokenKeys.loginChallengeKey()).build()
                    .parseSignedClaims(raw).getPayload();
        } catch (JwtException | IllegalArgumentException e) {
            throw new InvalidCredentialsException();
        }
    }
}
