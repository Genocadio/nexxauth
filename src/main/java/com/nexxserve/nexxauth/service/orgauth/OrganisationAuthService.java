package com.nexxserve.nexxauth.service.orgauth;

import com.nexxserve.nexxauth.dto.request.ChallengeVerifyRequest;
import com.nexxserve.nexxauth.dto.request.OrgLoginRequest;
import com.nexxserve.nexxauth.dto.request.VerificationRequest;
import com.nexxserve.nexxauth.dto.response.OrgAuthResponse;
import com.nexxserve.nexxauth.dto.response.OrgAuthStep;
import com.nexxserve.nexxauth.dto.response.VerificationRequestResponse;
import com.nexxserve.nexxauth.entity.AuthType;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.OrgIdentifierType;
import com.nexxserve.nexxauth.entity.OrgUserAction;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationAuthConfig;
import com.nexxserve.nexxauth.entity.OrganisationClient;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.VerificationDelivery;
import com.nexxserve.nexxauth.entity.VerificationPurpose;
import com.nexxserve.nexxauth.exception.AccountDeletedException;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.exception.ResourceNotFoundException;
import com.nexxserve.nexxauth.repository.OrganisationUserRepository;
import com.nexxserve.nexxauth.security.jwt.OrgJwtService;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.webhook.WebhookOutbox;
import com.nexxserve.nexxauth.service.organisation.OrganisationAuthConfigService;
import com.nexxserve.nexxauth.service.organisation.OrganisationSessionSettingsService;
import com.nexxserve.nexxauth.service.orguser.OrgUserInput;
import com.nexxserve.nexxauth.service.verification.OrgLoginChallengeService;
import com.nexxserve.nexxauth.service.verification.OrganisationVerificationService;
import com.nexxserve.nexxauth.util.BearerTokens;
import com.nexxserve.nexxauth.util.RequestInfo;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Organisation sign-in entry points: choosing the method of a login request,
 * completing a challenge, refresh and logout. The methods themselves live in
 * {@link OrgPasswordLogin} and {@link OrgCodeLogin}; registration and account
 * deletion in {@link OrgRegistrationService} and {@link OrgAccountDeletionService};
 * issuing the resulting tokens in {@link OrgSessionIssuer}.
 */
@Service
public class OrganisationAuthService {

    private final OrgAuthGate gate;
    private final OrgPasswordLogin passwordLogin;
    private final OrgCodeLogin codeLogin;
    private final OrgSessionIssuer sessionIssuer;
    private final OrgLoginChallengeService loginChallenges;
    private final OrganisationVerificationService verificationService;
    private final OrganisationUserRepository userRepository;
    private final OrganisationRefreshTokenService refreshTokenService;
    private final OrganisationAuthConfigService authConfigService;
    private final OrganisationSessionSettingsService sessionSettingsService;
    private final OrgUserActions orgUserActions;
    private final OrgJwtService orgJwtService;
    private final WebhookOutbox authWebhookEmitter;
    private final AuthAuditService audit;

    public OrganisationAuthService(OrgAuthGate gate, OrgPasswordLogin passwordLogin, OrgCodeLogin codeLogin,
                                   OrgSessionIssuer sessionIssuer, OrgLoginChallengeService loginChallenges,
                                   OrganisationVerificationService verificationService,
                                   OrganisationUserRepository userRepository,
                                   OrganisationRefreshTokenService refreshTokenService,
                                   OrganisationAuthConfigService authConfigService,
                                   OrganisationSessionSettingsService sessionSettingsService,
                                   OrgUserActions orgUserActions, OrgJwtService orgJwtService,
                                   WebhookOutbox authWebhookEmitter, AuthAuditService audit) {
        this.gate = gate;
        this.passwordLogin = passwordLogin;
        this.codeLogin = codeLogin;
        this.sessionIssuer = sessionIssuer;
        this.loginChallenges = loginChallenges;
        this.verificationService = verificationService;
        this.userRepository = userRepository;
        this.refreshTokenService = refreshTokenService;
        this.authConfigService = authConfigService;
        this.sessionSettingsService = sessionSettingsService;
        this.orgUserActions = orgUserActions;
        this.orgJwtService = orgJwtService;
        this.authWebhookEmitter = authWebhookEmitter;
        this.audit = audit;
    }

    /**
     * {@code POST /{slug}/auth/login}. The method is the request's, or inferred:
     * a code means VERIFY, a password PASSWORD, neither the organisation's
     * passwordless mode (which sends a code) or PASSWORD.
     */
    @Transactional
    public OrgAuthResponse login(String platformSlug, OrgLoginRequest request, String clientId,
                                 String authHeader, RequestInfo requestInfo) {
        OrganisationClient client = gate.client(clientId);
        gate.admit(client, OrgAuthGate.Action.LOGIN, request.captchaToken(), requestInfo);
        Organisation organisation = gate.organisation(platformSlug, client, request.organisationId());
        Step step = Step.of(stepClaims(authHeader, organisation), organisation, request);

        String code = request.resolvedVerificationCode();
        boolean hasCode = code != null && !code.isBlank();
        boolean hasPassword = request.password() != null && !request.password().isBlank();
        AuthType method = request.resolvedMode() != null ? request.resolvedMode()
                : hasCode ? AuthType.VERIFY
                : hasPassword ? AuthType.PASSWORD
                : defaultMethod(authConfigService.configOf(organisation));

        if (method != AuthType.VERIFY && step.identifier() == null) {
            // identifierType stays optional: the password path tries each
            // enabled identifier, the code path infers the channel.
            throw new BadRequestException("Identifier is required");
        }
        boolean byCode = method == AuthType.VERIFY || method == AuthType.OTP || method == AuthType.PASSWORDLESS;
        if (!byCode) {
            return passwordLogin.signIn(organisation, request, step.identifierType(), client, requestInfo);
        }
        if (hasCode) {
            return codeLogin.signIn(organisation, step.identifier(), step.identifierType(), code,
                    step.challengeUserId(), authHeader, client, requestInfo);
        }
        if (method == AuthType.VERIFY) {
            throw new BadRequestException("Verification code is required for VERIFY mode");
        }
        if (hasPassword && authConfigService.configOf(organisation).isPasswordEnabled()) {
            return passwordLogin.signIn(organisation, request, step.identifierType(), client, requestInfo);
        }
        return sendSignInCode(platformSlug, organisation, step, request, clientId);
    }

    /** Completes a login paused by a server-sent challenge (2FA or
     * verify-at-next-login). Once the obligation is cleared, the next one is
     * started if any, otherwise a full session is issued. */
    @Transactional
    public OrgAuthResponse verifyLoginChallenge(String platformSlug, ChallengeVerifyRequest request,
                                                String clientId, RequestInfo requestInfo) {
        var resolved = loginChallenges.resolve(request.challengeToken(), request.code());
        OrganisationUser user = resolved.user();
        if (user.isDeleted()) {
            throw new AccountDeletedException("This account has been deleted");
        }
        Organisation organisation = requireOnPlatform(user.getOrganisation(), platformSlug);
        OrganisationClient client = gate.client(clientId);
        if (client != null && !organisation.getId().equals(client.getOrganisation().getId())) {
            throw new BadRequestException("Client does not belong to the organisation of the challenge");
        }
        gate.requireRoleAllowed(client, user);
        // The challenge followed a correct password: same person.
        confirmPassword(user);

        if (resolved.purpose() == VerificationPurpose.EMAIL_VERIFICATION
                || resolved.purpose() == VerificationPurpose.PHONE_VERIFICATION) {
            loginChallenges.completeVerification(user, resolved.purpose(), Instant.now());
            var pending = passwordLogin.firstPendingObligation(authConfigService.configOf(organisation), user);
            if (pending != null) {
                return sessionIssuer.challenge(user,
                        loginChallenges.start(organisation, user, pending.purpose(), pending.channel()));
            }
        }
        audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.ORG_LOGIN_SUCCESS,
                resolved.identifier(), organisation.getSlug(), organisation.getId(),
                "challenge " + resolved.purpose().name());
        return sessionIssuer.signIn(user, client, requestInfo);
    }

    /** After an address was verified by code: issues the session only when the
     * caller already proved who they are, i.e. presents the gated / challenge
     * token issued to this same user in this organisation. Verifying a code
     * alone proves control of the address, not of the account, so without that
     * token no session is issued (empty result). */
    @Transactional
    public Optional<OrgAuthResponse> issueTokensForVerifiedUser(OrganisationUser user, String clientId,
                                                                String authHeader, RequestInfo requestInfo) {
        Claims claims = parseStepToken(authHeader);
        Long sessionUserId = claims == null ? null
                : OrgJwtService.sessionUserIdOf(claims, user.getOrganisation().getId());
        if (sessionUserId == null || !sessionUserId.equals(user.getId())) {
            return Optional.empty();
        }
        // Verified by the user who signed in with the password: same person.
        confirmPassword(user);
        return continueSignIn(user, clientId, requestInfo);
    }

    /**
     * After a step done with the sign-in's own action token (such as changing a
     * temporary password): the sign-in goes on, to a session or the next step.
     * Empty when {@code authHeader} is not that user's step token, e.g. an
     * ordinary access token.
     */
    @Transactional
    public Optional<OrgAuthResponse> continueAfterStep(OrganisationUser user, String clientId, String authHeader,
                                                       RequestInfo requestInfo) {
        Claims claims = parseStepToken(authHeader);
        Long sessionUserId = claims == null ? null
                : OrgJwtService.sessionUserIdOf(claims, user.getOrganisation().getId());
        if (sessionUserId == null || !sessionUserId.equals(user.getId())) {
            return Optional.empty();
        }
        return continueSignIn(user, clientId, requestInfo);
    }

    private Optional<OrgAuthResponse> continueSignIn(OrganisationUser user, String clientId,
                                                     RequestInfo requestInfo) {
        OrganisationClient client = gate.client(clientId);
        OrganisationUser withRoles = userRepository.findWithRolesById(user.getId()).orElse(user);
        gate.requireRoleAllowed(client, withRoles);
        return Optional.of(sessionIssuer.signIn(withRoles, client, requestInfo));
    }

    @Transactional
    public OrgAuthResponse refresh(String platformSlug, String rawRefreshToken, RequestInfo requestInfo) {
        OrganisationUser subject = refreshTokenService.resolveSubject(rawRefreshToken);
        requireOnPlatform(subject.getOrganisation(), platformSlug);
        if (orgUserActions.hasPendingGatingAction(subject)) {
            // No new session while a required step is open: the app gets the
            // steps (what to tell the user) and an action token to do them. The
            // refresh token is neither used up nor revoked, so it works again
            // once the step is done.
            Organisation organisation = subject.getOrganisation();
            OrgAuthResponse blocked = sessionIssuer.gated(subject);
            audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.ORG_REFRESH_BLOCKED,
                    OrgUserInput.auditName(subject), organisation.getSlug(), organisation.getId(),
                    "steps=" + blocked.actions());
            return blocked;
        }
        OrganisationClient client = refreshTokenService.clientOf(rawRefreshToken);
        String lastIp = refreshTokenService.ipOf(rawRefreshToken);
        var rotation = refreshTokenService.rotateWithSubject(rawRefreshToken,
                user -> sessionSettingsService.refreshTokenTtl(user.getOrganisation(), client));
        OrganisationUser user = rotation.subject();
        Organisation organisation = user.getOrganisation();
        audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.ORG_REFRESH,
                OrgUserInput.auditName(user), organisation.getSlug(), organisation.getId(), null);
        // A session is not tied to an IP (networks change), but a move is logged.
        String ip = requestInfo == null ? null : requestInfo.ip();
        if (ip != null && !ip.equals(lastIp)) {
            refreshTokenService.recordIp(rotation.newToken(), ip);
            if (lastIp != null) {
                audit.logPersisted(LogLevel.INFO, LogCategory.SECURITY, AuthAuditService.ORG_REFRESH_IP_CHANGED,
                        OrgUserInput.auditName(user), organisation.getSlug(), organisation.getId(),
                        "from=" + lastIp + " to=" + ip);
            }
        }
        return sessionIssuer.refreshed(user, rotation.newToken(), client, requestInfo);
    }

    @Transactional
    public void logout(String platformSlug, String rawRefreshToken) {
        refreshTokenService.findSubjectForAudit(rawRefreshToken).ifPresent(user -> {
            Organisation organisation = requireOnPlatform(user.getOrganisation(), platformSlug);
            audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.ORG_LOGOUT,
                    OrgUserInput.auditName(user), organisation.getSlug(), organisation.getId(), null);
            authWebhookEmitter.userSessionRevoked(user, "LOGOUT");
        });
        refreshTokenService.revoke(rawRefreshToken);
    }

    /** Passwordless sign-in without a code yet: send one, answer with the
     * pending-step token the code is typed back with. */
    private OrgAuthResponse sendSignInCode(String platformSlug, Organisation organisation, Step step,
                                           OrgLoginRequest request, String clientId) {
        // The code is bound to this request: it is typed back with this very
        // token, from the same IP.
        VerificationRequestResponse sent = verificationService.request(platformSlug,
                new VerificationRequest(step.identifier(), step.identifierType(), null,
                        VerificationPurpose.LOGIN_OTP, VerificationDelivery.OTP, request.organisationId()), clientId);
        // The account is not identified yet, so the step names no address.
        OrgAuthStep codeStep = new OrgAuthStep(OrgUserAction.OTP_NEEDED, OrgAuthStep.Level.REQUIRED,
                OrgAuthStep.Reason.SIGN_IN_CODE, null, null, true,
                new OrgAuthStep.Endpoint("POST", "/" + platformSlug + "/auth/login"), false);
        return OrgAuthResponse.actionRequired(sent.accessToken(), sent.expiresInSeconds(), null, List.of(codeStep));
    }

    /**
     * What a login request is about: its identifier, completed from the
     * pending-step token of an earlier response when the request omits it,
     * and the user that token names after a correct password.
     */
    private record Step(String identifier, OrgIdentifierType identifierType, Long challengeUserId) {

        static Step of(Claims claims, Organisation organisation, OrgLoginRequest request) {
            String identifier = blankToNull(request.identifier());
            OrgIdentifierType type = request.identifierType();
            if (claims == null) {
                return new Step(identifier, type, null);
            }
            if (identifier == null) {
                identifier = blankToNull(claims.get(OrgJwtService.CLAIM_IDENTIFIER, String.class));
            }
            if (type == null) {
                type = identifierTypeOf(claims.get(OrgJwtService.CLAIM_IDENTIFIER_TYPE, String.class));
            }
            return new Step(identifier, type, OrgJwtService.sessionUserIdOf(claims, organisation.getId()));
        }
    }

    /** Claims of a valid pending-step token of {@code organisation}; tokens of
     * another organisation are ignored. */
    private Claims stepClaims(String authHeader, Organisation organisation) {
        Claims claims = parseStepToken(authHeader);
        return claims != null && organisation.getId().equals(OrgJwtService.orgIdOf(claims)) ? claims : null;
    }

    /** The claims of the Bearer step token, or null when there is none or it
     * is invalid or expired: such a request is treated as having no step. */
    private Claims parseStepToken(String authHeader) {
        String raw = BearerTokens.of(authHeader);
        if (raw == null) {
            return null;
        }
        try {
            return orgJwtService.parseActionToken(raw);
        } catch (JwtException | IllegalArgumentException e) {
            return null;
        }
    }

    private static Organisation requireOnPlatform(Organisation organisation, String platformSlug) {
        if (!organisation.isOnPlatform(platformSlug)) {
            throw ResourceNotFoundException.of("Organisation", organisation.getId());
        }
        return organisation;
    }

    private void confirmPassword(OrganisationUser user) {
        if (user.isPasswordUnconfirmed()) {
            user.setPasswordUnconfirmed(false);
            userRepository.save(user);
        }
    }

    private static AuthType defaultMethod(OrganisationAuthConfig config) {
        boolean passwordless = !config.isPasswordEnabled()
                || config.getAuthType() == AuthType.OTP || config.getAuthType() == AuthType.PASSWORDLESS;
        return passwordless ? AuthType.PASSWORDLESS : AuthType.PASSWORD;
    }

    private static OrgIdentifierType identifierTypeOf(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return OrgIdentifierType.valueOf(value);
        } catch (IllegalArgumentException e) {
            return null; // an unknown type in a token counts as none given
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
