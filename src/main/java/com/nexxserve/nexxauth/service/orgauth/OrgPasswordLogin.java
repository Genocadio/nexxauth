package com.nexxserve.nexxauth.service.orgauth;

import com.nexxserve.nexxauth.dto.request.OrgLoginRequest;
import com.nexxserve.nexxauth.dto.response.OrgAuthResponse;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.OrgIdentifierType;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationAuthConfig;
import com.nexxserve.nexxauth.entity.OrganisationClient;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.SignInMethod;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationPurpose;
import com.nexxserve.nexxauth.exception.AccountDeletedException;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.exception.InvalidCredentialsException;
import com.nexxserve.nexxauth.exception.PasswordExpiredException;
import com.nexxserve.nexxauth.security.lockout.AccountLockoutService;
import com.nexxserve.nexxauth.security.lockout.AuthTiming;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.organisation.OrganisationAuthConfigService;
import com.nexxserve.nexxauth.service.verification.OrgLoginChallengeService;
import com.nexxserve.nexxauth.util.RequestInfo;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Sign-in with a password. Two lockout buckets apply, one per identifier and
 * one per account, and every failure path burns the same hashing time so the
 * response time does not reveal which check failed. A correct password may
 * still end in a challenge (2FA, or an address to verify at next login)
 * instead of a session.
 */
@Component
class OrgPasswordLogin {

    /** A login obligation still open after the password: what to verify, and where. */
    record LoginObligation(VerificationPurpose purpose, VerificationChannel channel) {
    }

    private final OrgUserLookup userLookup;
    private final OrgAuthGate gate;
    private final OrgSessionIssuer sessionIssuer;
    private final OrgLoginChallengeService loginChallenges;
    private final OrganisationAuthConfigService authConfigService;
    private final PasswordEncoder passwordEncoder;
    private final AuthTiming authTiming;
    private final AccountLockoutService accountLockout;
    private final AuthRiskService authRiskService;
    private final AuthAuditService audit;
    private final OrgUserActions orgUserActions;
    private final SignInMethods methods;

    OrgPasswordLogin(OrgUserLookup userLookup, OrgAuthGate gate, OrgSessionIssuer sessionIssuer,
                     OrgLoginChallengeService loginChallenges, OrganisationAuthConfigService authConfigService,
                     PasswordEncoder passwordEncoder, AuthTiming authTiming, AccountLockoutService accountLockout,
                     AuthRiskService authRiskService, AuthAuditService audit, OrgUserActions orgUserActions,
                     SignInMethods methods) {
        this.methods = methods;
        this.orgUserActions = orgUserActions;
        this.userLookup = userLookup;
        this.gate = gate;
        this.sessionIssuer = sessionIssuer;
        this.loginChallenges = loginChallenges;
        this.authConfigService = authConfigService;
        this.passwordEncoder = passwordEncoder;
        this.authTiming = authTiming;
        this.accountLockout = accountLockout;
        this.authRiskService = authRiskService;
        this.audit = audit;
    }

    OrgAuthResponse signIn(Organisation organisation, OrgLoginRequest request, OrgIdentifierType identifierType,
                           OrganisationClient client, RequestInfo requestInfo) {
        String password = request.password();
        if (password == null || password.isBlank()) {
            throw new BadRequestException("Password is required for the PASSWORD auth method");
        }
        String identifier = request.identifier().trim();
        OrganisationUser user = account(organisation, identifier, identifierType, password);
        verifyPassword(organisation, user, identifier, password);

        OrganisationAuthConfig config = authConfigService.configOf(organisation);
        requireNotExpired(organisation, config, user, identifier);
        accountLockout.clearFailures(organisation.getId(), identifier);
        accountLockout.clearUserFailures(organisation.getId(), user.getId());
        audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.ORG_LOGIN_SUCCESS, identifier,
                organisation.getSlug(), organisation.getId(), null);
        gate.requireRoleAllowed(client, user);
        methods.requireClientAllows(client, user, SignInMethod.PASSWORD);

        // 2FA and an admin-set "verify at next login" are solved on the
        // challenge endpoint before any token is handed out.
        LoginObligation pending = obligationAfterPassword(config, user, client);
        if (pending != null) {
            return sessionIssuer.challenge(user,
                    loginChallenges.start(organisation, user, pending.purpose(), pending.channel()));
        }
        return sessionIssuer.signIn(user, client, requestInfo);
    }

    /** The code a correct password must still be followed by, through {@code client}, or null. */
    LoginObligation obligationAfterPassword(OrganisationAuthConfig config, OrganisationUser user,
                                            OrganisationClient client) {
        LoginObligation pending = firstPendingObligation(config, user);
        if (pending == null && authRiskService.isMfaRequired(client, user)) {
            pending = new LoginObligation(VerificationPurpose.TWO_FACTOR,
                    user.getPrimaryEmail() != null ? VerificationChannel.EMAIL : VerificationChannel.SMS);
        }
        return pending;
    }

    /**
     * First unresolved login obligation of {@code user}, or null when tokens
     * can be issued straight away. Address-verification flags come before 2FA
     * so a code an admin forced is consumed before the standing MFA rule.
     */
    LoginObligation firstPendingObligation(OrganisationAuthConfig config, OrganisationUser user) {
        // Only once its deadline has passed, and only while a code can be sent:
        // demanding one that cannot be sent would lock the user out.
        if (orgUserActions.verificationRequiredNow(user, VerificationChannel.EMAIL)) {
            return new LoginObligation(VerificationPurpose.EMAIL_VERIFICATION, VerificationChannel.EMAIL);
        }
        if (orgUserActions.verificationRequiredNow(user, VerificationChannel.SMS)) {
            return new LoginObligation(VerificationPurpose.PHONE_VERIFICATION, VerificationChannel.SMS);
        }
        // Organisation-wide, or the user's own choice.
        if (!config.isTwoFactorEnabled() && !user.isTwoFactorEnabled()) {
            return null;
        }
        // A verified address first: the code must reach the user, not whoever typed the address.
        VerificationChannel channel = user.isEmailVerified() ? VerificationChannel.EMAIL
                : user.isPhoneVerified() ? VerificationChannel.SMS
                : user.getPrimaryEmail() != null ? VerificationChannel.EMAIL
                : user.getPrimaryPhone() != null ? VerificationChannel.SMS : null;
        if (channel == null) {
            throw new BadRequestException("Two-factor authentication requires a verified email or phone number");
        }
        return new LoginObligation(VerificationPurpose.TWO_FACTOR, channel);
    }

    /** The account to check the password against, after the lockout checks
     * that need no account (identifier bucket) and those that do (account bucket). */
    private OrganisationUser account(Organisation organisation, String identifier,
                                     OrgIdentifierType identifierType, String password) {
        if (accountLockout.isLocked(organisation.getId(), identifier)) {
            authTiming.equalsUnknown(password);
            throw new InvalidCredentialsException();
        }
        if (!methods.enabled(organisation, authConfigService.configOf(organisation), SignInMethod.PASSWORD, null)) {
            throw rejected(organisation, identifier, password, null);
        }
        OrganisationUser user = userLookup.bySignInIdentifierOrField(organisation, identifier, identifierType)
                .orElseThrow(() -> rejected(organisation, identifier, password, null));
        if (user.isDeleted()) {
            rejected(organisation, identifier, password, "account_deleted");
            throw new AccountDeletedException("This account has been deleted");
        }
        // One user can be addressed by username, email, phone or a login field,
        // and each would otherwise get its own failure budget.
        if (accountLockout.isUserLocked(organisation.getId(), user.getId())) {
            authTiming.equalsUnknown(password);
            audit.orgLoginFailure(organisation, identifier, "locked");
            throw new InvalidCredentialsException();
        }
        return user;
    }

    /**
     * Three independent reasons a password login fails besides a wrong
     * password: the user has no password auth, is limited to codes, or is
     * disabled. The hash check runs first so its time is spent either way.
     */
    private void verifyPassword(Organisation organisation, OrganisationUser user, String identifier,
                                String password) {
        String hash = user.getPasswordHash();
        boolean matches = hash != null ? passwordEncoder.matches(password, hash) : authTiming.equalsUnknown(password);
        if (user.isEnabled() && matches && methods.accountAllows(user, SignInMethod.PASSWORD)) {
            return;
        }
        audit.orgLoginFailure(organisation, identifier, null);
        accountLockout.recordFailure(organisation.getId(), identifier);
        if (accountLockout.recordUserFailure(organisation.getId(), user.getId())) {
            audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, AuthAuditService.ACCOUNT_LOCKED,
                    identifier, organisation.getSlug(), organisation.getId(), "user " + user.getId());
        }
        throw new InvalidCredentialsException();
    }

    private void requireNotExpired(Organisation organisation, OrganisationAuthConfig config,
                                   OrganisationUser user, String identifier) {
        if (!authConfigService.isPasswordExpired(config, user)) {
            return;
        }
        audit.orgLoginFailure(organisation, identifier, "password_expired");
        String message = config.getPasswordExpiryMessage();
        throw message != null && !message.isBlank()
                ? new PasswordExpiredException(message) : new PasswordExpiredException();
    }

    /** Audits a failure, counts it against the identifier and spends the hashing time. */
    private InvalidCredentialsException rejected(Organisation organisation, String identifier, String password,
                                                 String detail) {
        audit.orgLoginFailure(organisation, identifier, detail);
        accountLockout.recordFailure(organisation.getId(), identifier);
        authTiming.equalsUnknown(password);
        return new InvalidCredentialsException();
    }
}
