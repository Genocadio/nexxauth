package com.nexxserve.nexxauth.service.orgauth;

import com.nexxserve.nexxauth.dto.response.OrgAuthResponse;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.OrgIdentifierType;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationClient;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.OrganisationVerificationToken;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationPurpose;
import com.nexxserve.nexxauth.exception.AccountDeletedException;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.exception.InvalidCredentialsException;
import com.nexxserve.nexxauth.repository.OrganisationUserRepository;
import com.nexxserve.nexxauth.repository.OrganisationVerificationTokenRepository;
import com.nexxserve.nexxauth.security.lockout.AccountLockoutService;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.webhook.WebhookOutbox;
import com.nexxserve.nexxauth.service.organisation.OrganisationAuthConfigService;
import com.nexxserve.nexxauth.service.verification.OrgVerificationCodes;
import com.nexxserve.nexxauth.service.verification.VerificationAttemptRecorder;
import com.nexxserve.nexxauth.util.RequestInfo;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;

/**
 * Sign-in with a one-time code. Two kinds of code arrive here:
 * <ul>
 *   <li>a challenge completion: the password was already verified and the
 *       caller holds that step's token, naming the user. Only codes the server
 *       sent to that user for the pending step count (2FA, or an address
 *       verification forced at login);</li>
 *   <li>a passwordless sign-in: only a LOGIN_OTP code counts, and only when the
 *       organisation allows code sign-in on that channel.</li>
 * </ul>
 * No account lockout applies here, deliberately: the lockout guards the
 * password, and anyone can trip it. Sign-in by a code sent to the owner stays
 * open so the owner can always get in; codes have their own limits (attempts
 * per code, resend interval, per-IP rate limits).
 */
@Component
class OrgCodeLogin {

    private final OrgUserLookup userLookup;
    private final OrgAuthGate gate;
    private final OrgSessionIssuer sessionIssuer;
    private final OrganisationVerificationTokenRepository tokenRepository;
    private final OrganisationUserRepository userRepository;
    private final OrganisationAuthConfigService authConfigService;
    private final OrganisationRefreshTokenService refreshTokenService;
    private final VerificationAttemptRecorder attemptRecorder;
    private final AccountLockoutService accountLockout;
    private final AuthRiskService authRiskService;
    private final WebhookOutbox authWebhookEmitter;
    private final AuthAuditService audit;
    private final OrgVerificationCodes codes;

    private final OrgStepEvents stepEvents;

    OrgCodeLogin(OrgUserLookup userLookup, OrgAuthGate gate, OrgSessionIssuer sessionIssuer,
                 OrganisationVerificationTokenRepository tokenRepository, OrganisationUserRepository userRepository,
                 OrganisationAuthConfigService authConfigService,
                 OrganisationRefreshTokenService refreshTokenService, VerificationAttemptRecorder attemptRecorder,
                 AccountLockoutService accountLockout, AuthRiskService authRiskService,
                 WebhookOutbox authWebhookEmitter, AuthAuditService audit, OrgVerificationCodes codes, OrgStepEvents stepEvents) {
        this.stepEvents = stepEvents;
        this.userLookup = userLookup;
        this.gate = gate;
        this.sessionIssuer = sessionIssuer;
        this.tokenRepository = tokenRepository;
        this.userRepository = userRepository;
        this.authConfigService = authConfigService;
        this.refreshTokenService = refreshTokenService;
        this.attemptRecorder = attemptRecorder;
        this.accountLockout = accountLockout;
        this.authRiskService = authRiskService;
        this.authWebhookEmitter = authWebhookEmitter;
        this.audit = audit;
        this.codes = codes;
    }

    /**
     * @param challengeUserId the user of a pending challenge, or null for passwordless sign-in
     * @param authHeader      the step token sent with the code: for a passwordless sign-in, the
     *                        verification token returned when the code was requested
     */
    OrgAuthResponse signIn(Organisation organisation, String identifier, OrgIdentifierType identifierType,
                           String code, Long challengeUserId, String authHeader, OrganisationClient client,
                           RequestInfo requestInfo) {
        if (code == null || code.isBlank()) {
            throw new BadRequestException("A verification code is required");
        }
        if (identifier == null || identifier.isBlank()) {
            throw new BadRequestException("Identifier is required");
        }
        VerificationChannel channel = OrgUserLookup.channelOf(identifierType, identifier);
        String address = OrgUserLookup.normalize(channel, identifier);
        boolean challenge = challengeUserId != null;
        if (!challenge) {
            requirePasswordlessAllowed(organisation, channel, identifier);
        }
        OrganisationVerificationToken token = findToken(organisation, channel, address, challengeUserId)
                .orElseThrow(() -> failure(organisation, identifier, "otp_no_token"));
        if (!challenge && token.getBindingHash() == null) {
            // Only a code asked for to sign in, and typed back with its token,
            // signs in: never one sent for something else (account deletion).
            throw failure(organisation, identifier, "otp_unbound");
        }
        codes.requireBinding(organisation, token, challenge ? null : codes.bindingOf(authHeader));
        if (!OrgVerificationCodes.matches(code, token)) {
            // Own transaction: the throw rolls this request back, which would
            // otherwise erase the attempt and disable max-attempts.
            attemptRecorder.recordFailure(token, Instant.now());
            throw failure(organisation, identifier, "otp_invalid");
        }
        token.setConsumedAt(Instant.now());

        OrganisationUser user = accountOf(token, organisation, channel, address, identifier);
        requireUsable(user, organisation, identifier, challenge);
        markAddressVerified(user, token.getPurpose(), identifier);
        if (challenge) {
            // Password and address proven by the same person.
            user.setPasswordUnconfirmed(false);
        } else if (user.isPasswordUnconfirmed()) {
            claimByAddressOwner(organisation, user, channel, address);
        }
        accountLockout.clearFailures(organisation.getId(), identifier);
        accountLockout.clearUserFailures(organisation.getId(), user.getId());
        audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.ORG_LOGIN_SUCCESS, identifier,
                organisation.getSlug(), organisation.getId(), "verify");
        gate.requireRoleAllowed(client, user);
        authRiskService.enforceAllowedAuthMethod(client, user, "OTP");
        return sessionIssuer.signIn(user, client, requestInfo);
    }

    /** The active code for the address: for a challenge, one of the step codes
     * sent to that very user; otherwise a LOGIN_OTP code. */
    private Optional<OrganisationVerificationToken> findToken(Organisation organisation, VerificationChannel channel,
                                                              String address, Long challengeUserId) {
        Long orgId = organisation.getId();
        Instant now = Instant.now();
        if (challengeUserId == null) {
            return tokenRepository.findActive(orgId, VerificationPurpose.LOGIN_OTP, channel, address, now);
        }
        return tokenRepository.findActive(orgId, VerificationPurpose.TWO_FACTOR, channel, address, now)
                .or(() -> tokenRepository.findActive(orgId, VerificationPurpose.EMAIL_VERIFICATION, channel, address, now))
                .or(() -> tokenRepository.findActive(orgId, VerificationPurpose.PHONE_VERIFICATION, channel, address, now))
                .filter(t -> t.getOrganisationUser() != null
                        && challengeUserId.equals(t.getOrganisationUser().getId()));
    }

    /** The account the code was sent to: the token's owner or, for a code
     * requested before the account was known, the owner of the address.
     * Never a user named by the caller. */
    private OrganisationUser accountOf(OrganisationVerificationToken token, Organisation organisation,
                                       VerificationChannel channel, String address, String identifier) {
        if (token.getOrganisationUser() != null) {
            return token.getOrganisationUser();
        }
        OrgIdentifierType type = channel == VerificationChannel.EMAIL ? OrgIdentifierType.EMAIL : OrgIdentifierType.PHONE;
        return userLookup.bySignInIdentifier(organisation, address, type)
                .orElseThrow(() -> failure(organisation, identifier, "otp_no_account"));
    }

    private void requireUsable(OrganisationUser user, Organisation organisation, String identifier, boolean challenge) {
        if (user.isDeleted()) {
            audit.orgLoginFailure(organisation, identifier, "account_deleted");
            throw new AccountDeletedException("This account has been deleted");
        }
        if (!user.isEnabled()) {
            throw failure(organisation, identifier, "disabled");
        }
        boolean otpAllowed = user.getLoginMethod() == null || user.getLoginMethod().allowsOtp();
        if (!challenge && !otpAllowed) {
            throw failure(organisation, identifier, "otp_not_allowed");
        }
    }

    /** A code for an address-verification step also proves the address. */
    private void markAddressVerified(OrganisationUser user, VerificationPurpose purpose, String identifier) {
        Instant now = Instant.now();
        OrgStepEvents.Snapshot steps = OrgStepEvents.before(user);
        if (purpose == VerificationPurpose.EMAIL_VERIFICATION) {
            user.getEmails().stream().filter(e -> e.getEmail().equalsIgnoreCase(identifier)).findFirst()
                    .ifPresentOrElse(e -> e.setVerifiedAt(now), () -> {
                        if (user.getEmails().isEmpty()) user.addEmail(identifier, true, now);
                    });
            user.setRequireEmailVerificationAtNextLogin(false);
            stepEvents.after(user, steps);
            userRepository.save(user);
        } else if (purpose == VerificationPurpose.PHONE_VERIFICATION) {
            user.getPhones().stream().filter(p -> p.getPhone().equals(identifier)).findFirst()
                    .ifPresentOrElse(p -> p.setVerifiedAt(now), () -> {
                        if (user.getPhones().isEmpty()) user.addPhone(identifier, true, now);
                    });
            user.setRequirePhoneVerificationAtNextLogin(false);
            stepEvents.after(user, steps);
            userRepository.save(user);
        }
    }

    /**
     * The owner of an address signed in by code on an account whose password
     * was chosen before anyone proved that address (see
     * {@link OrganisationUser#isPasswordUnconfirmed()}). Whoever set the
     * password may not be the owner (pre-registration with someone else's
     * email), so every existing session is revoked and the password removed:
     * the owner continues with codes and can set a new password by reset.
     */
    private void claimByAddressOwner(Organisation organisation, OrganisationUser user,
                                     VerificationChannel channel, String address) {
        refreshTokenService.revokeAllForUser(user.getId());
        if (user.getPasswordHash() != null) {
            // The login method is left as it is: with no password, password
            // sign-in fails anyway, and one the owner sets by reset works.
            authConfigService.clearAuth(user);
        }
        Instant now = Instant.now();
        if (channel == VerificationChannel.EMAIL) {
            user.getEmails().stream().filter(e -> e.getEmail().equalsIgnoreCase(address) && e.getVerifiedAt() == null)
                    .findFirst().ifPresent(e -> e.setVerifiedAt(now));
        } else {
            user.getPhones().stream().filter(p -> p.getPhone().equals(address) && p.getVerifiedAt() == null)
                    .findFirst().ifPresent(p -> p.setVerifiedAt(now));
        }
        user.setPasswordUnconfirmed(false);
        user.bumpDataHash();
        userRepository.save(user);
        audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, AuthAuditService.ORG_ACCOUNT_CLAIMED,
                address, organisation.getSlug(), organisation.getId(),
                "sessions revoked, unconfirmed password removed");
        authWebhookEmitter.userSessionRevoked(user, "ACCOUNT_CLAIMED_BY_ADDRESS_OWNER");
    }

    /** Passwordless sign-in must be on for the organisation and allowed on the
     * identifier's channel: an org that turned off email (or phone) sign-in
     * must not be enterable through a code sent there. */
    private void requirePasswordlessAllowed(Organisation organisation, VerificationChannel channel,
                                            String identifier) {
        boolean channelAllowed = channel == VerificationChannel.EMAIL
                ? organisation.isEmailCanLogin() : organisation.isPhoneCanLogin();
        if (!authConfigService.configOf(organisation).isOtpLoginEnabled() || !channelAllowed) {
            throw failure(organisation, identifier, "otp_login_not_allowed");
        }
    }

    private InvalidCredentialsException failure(Organisation organisation, String identifier, String detail) {
        audit.orgLoginFailure(organisation, identifier, detail);
        return new InvalidCredentialsException();
    }
}
