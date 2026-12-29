package com.nexxserve.nexxauth.service.orgauth;

import com.nexxserve.nexxauth.dto.request.OrgSignInCodeRequest;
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
import com.nexxserve.nexxauth.entity.SignInMethod;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationDelivery;
import com.nexxserve.nexxauth.entity.VerificationPurpose;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.exception.InvalidCredentialsException;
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

import java.util.List;
import java.util.Optional;

/**
 * Organisation sign-in entry points: starting a sign-in ({@code /login}),
 * finishing or resending its code ({@code /login/code}), refresh and logout. The methods themselves live in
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
    private final SignInMethods methods;

    public OrganisationAuthService(OrgAuthGate gate, OrgPasswordLogin passwordLogin, OrgCodeLogin codeLogin,
                                   OrgSessionIssuer sessionIssuer, OrgLoginChallengeService loginChallenges,
                                   OrganisationVerificationService verificationService,
                                   OrganisationUserRepository userRepository,
                                   OrganisationRefreshTokenService refreshTokenService,
                                   OrganisationAuthConfigService authConfigService,
                                   OrganisationSessionSettingsService sessionSettingsService,
                                   OrgUserActions orgUserActions, OrgJwtService orgJwtService,
                                   WebhookOutbox authWebhookEmitter, AuthAuditService audit,
                                   SignInMethods methods) {
        this.methods = methods;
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
     * {@code POST /{slug}/auth/login}: starts a sign-in. A password signs in,
     * or opens a step whose code was just sent; {@code CODE} sends a code.
     * Every code is then finished at {@link #signInWithCode}.
     */
    @Transactional
    public OrgAuthResponse login(String platformSlug, OrgLoginRequest request, String clientId,
                                 RequestInfo requestInfo) {
        OrganisationClient client = gate.client(clientId);
        gate.admit(client, OrgAuthGate.Action.LOGIN, request.captchaToken(), requestInfo);
        Organisation organisation = gate.organisation(platformSlug, client, request.organisationId());
        boolean hasPassword = request.password() != null && !request.password().isBlank();
        SignInMethod method = request.authType() != null ? request.authType()
                : hasPassword ? SignInMethod.PASSWORD
                : defaultMethod(authConfigService.configOf(organisation));
        String identifier = request.identifier().trim();
        if (method == SignInMethod.PASSWORD) {
            return passwordLogin.signIn(organisation, request, request.identifierType(), client, requestInfo);
        }
        return sendSignInCode(platformSlug, organisation, client, identifier, request.identifierType(),
                request.organisationId(), clientId);
    }

    /**
     * {@code POST /{slug}/auth/login/code}: the code a sign-in sent, whatever
     * it is for (passwordless, two-step, an address to verify at sign-in),
     * with the action token of the response that sent it. The token says
     * which sign-in, and for a two-step code which user.
     */
    @Transactional
    public OrgAuthResponse signInWithCode(String platformSlug, OrgSignInCodeRequest request, String clientId,
                                          String authHeader, RequestInfo requestInfo) {
        OrganisationClient client = gate.client(clientId);
        gate.admit(client, OrgAuthGate.Action.LOGIN, request.captchaToken(), requestInfo);
        Claims claims = requireStepToken(authHeader);
        Organisation organisation = gate.organisation(platformSlug, client, OrgJwtService.orgIdOf(claims));
        Step step = Step.of(claims, organisation);
        return codeLogin.signIn(organisation, step.identifier(), step.identifierType(), request.code().trim(),
                step.challengeUserId(), authHeader, client, requestInfo);
    }

    /**
     * {@code POST /{slug}/auth/login/code/resend}: a new code for the sign-in
     * of this action token, and a new token for it (the old code stops
     * working). The usual wait between two codes applies.
     */
    @Transactional
    public OrgAuthResponse resendSignInCode(String platformSlug, String clientId, String authHeader) {
        OrganisationClient client = gate.client(clientId);
        Claims claims = requireStepToken(authHeader);
        Organisation organisation = gate.organisation(platformSlug, client, OrgJwtService.orgIdOf(claims));
        Step step = Step.of(claims, organisation);
        String stage = OrgJwtService.stageOf(claims);
        if (OrgJwtService.STAGE_CHALLENGE.equals(stage) && step.challengeUserId() != null) {
            OrganisationUser user = userRepository.findWithRolesById(step.challengeUserId())
                    .filter(u -> u.isEnabled() && !u.isDeleted())
                    .orElseThrow(InvalidCredentialsException::new);
            var pending = passwordLogin.obligationAfterPassword(authConfigService.configOf(organisation), user,
                    client);
            if (pending == null) {
                throw new BadRequestException("No code is due for this sign-in: start it again");
            }
            return sessionIssuer.challenge(user,
                    loginChallenges.start(organisation, user, pending.purpose(), pending.channel()));
        }
        boolean signInCode = OrgJwtService.STAGE_VERIFICATION.equals(stage)
                && VerificationPurpose.LOGIN_OTP.name().equals(claims.get(OrgJwtService.CLAIM_PURPOSE, String.class));
        if (!signInCode || step.identifier() == null) {
            throw new BadRequestException("This token is not of a sign-in waiting for a code");
        }
        return sendSignInCode(platformSlug, organisation, client, step.identifier(), step.identifierType(),
                null, clientId);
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

    /** Passwordless sign-in: send a code, answer with the token it is typed back with. */
    private OrgAuthResponse sendSignInCode(String platformSlug, Organisation organisation, OrganisationClient client,
                                           String identifier, OrgIdentifierType identifierType,
                                           Long organisationId, String clientId) {
        // Refused before anything is sent: a code that could not sign in is
        // noise in the user's inbox. Nothing here depends on the account.
        VerificationChannel channel = OrgUserLookup.channelOf(identifierType, identifier);
        if (!methods.enabled(organisation, authConfigService.configOf(organisation), SignInMethod.CODE, channel)) {
            throw new BadRequestException("Sign-in by code is not available for this identifier");
        }
        methods.requireClientAllows(client, null, SignInMethod.CODE);
        // The code is bound to this request: it is typed back with this very
        // token, from the same IP.
        VerificationRequestResponse sent = verificationService.request(platformSlug,
                new VerificationRequest(identifier, identifierType, null,
                        VerificationPurpose.LOGIN_OTP, VerificationDelivery.OTP, organisationId), clientId);
        // The account is not identified yet, so the step names no address.
        OrgAuthStep codeStep = new OrgAuthStep(OrgUserAction.OTP_NEEDED, OrgAuthStep.Level.REQUIRED,
                OrgAuthStep.Reason.SIGN_IN_CODE, null, null, true,
                new OrgAuthStep.Endpoint("POST", "/" + platformSlug + "/auth/login/code"), false);
        return OrgAuthResponse.actionRequired(sent.accessToken(), sent.expiresInSeconds(), null, List.of(codeStep));
    }

    /** What a code is for, from the action token of the sign-in that sent it:
     * the address, and after a correct password the user. */
    private record Step(String identifier, OrgIdentifierType identifierType, Long challengeUserId) {

        static Step of(Claims claims, Organisation organisation) {
            return new Step(blankToNull(claims.get(OrgJwtService.CLAIM_IDENTIFIER, String.class)),
                    identifierTypeOf(claims.get(OrgJwtService.CLAIM_IDENTIFIER_TYPE, String.class)),
                    OrgJwtService.sessionUserIdOf(claims, organisation.getId()));
        }
    }

    /** The claims of the Bearer action token: 400 without one, 401 when it is
     * invalid or expired (the sign-in must start again). */
    private Claims requireStepToken(String authHeader) {
        if (BearerTokens.of(authHeader) == null) {
            throw new BadRequestException("Send the actionToken of the response that sent the code "
                    + "as Authorization: Bearer");
        }
        Claims claims = parseStepToken(authHeader);
        if (claims == null) {
            throw new InvalidCredentialsException();
        }
        return claims;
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

    private static SignInMethod defaultMethod(OrganisationAuthConfig config) {
        boolean passwordless = !config.isPasswordEnabled()
                || config.getAuthType() == AuthType.OTP || config.getAuthType() == AuthType.PASSWORDLESS;
        return passwordless ? SignInMethod.CODE : SignInMethod.PASSWORD;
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
