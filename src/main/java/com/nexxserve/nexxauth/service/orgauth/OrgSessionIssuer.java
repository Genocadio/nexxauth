package com.nexxserve.nexxauth.service.orgauth;

import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.webhook.WebhookOutbox;
import com.nexxserve.nexxauth.service.organisation.OrgKeyService;
import com.nexxserve.nexxauth.service.organisation.OrganisationSessionService;
import com.nexxserve.nexxauth.service.organisation.OrganisationSessionSettingsService;
import com.nexxserve.nexxauth.service.orguser.OrgUserInput;
import com.nexxserve.nexxauth.service.orguser.OrganisationUserFieldService;
import com.nexxserve.nexxauth.dto.response.LoginChallenge;
import com.nexxserve.nexxauth.dto.response.OrgAuthResponse;
import com.nexxserve.nexxauth.dto.response.OrgAuthStep;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.OrgUserAction;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationClient;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.mapper.OrganisationUserMapper;
import com.nexxserve.nexxauth.security.jwt.OrgJwtService;
import com.nexxserve.nexxauth.util.RequestInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns an authenticated organisation user into the response of an auth
 * endpoint: a full session (access + refresh token), a gated token while a
 * required action is pending, or a challenge token while a sign-in step
 * (2FA, address verification) is open.
 */
@Component
public class OrgSessionIssuer {

    private static final Logger log = LoggerFactory.getLogger(OrgSessionIssuer.class);

    private final OrgJwtService orgJwtService;
    private final OrgKeyService orgKeyService;
    private final OrgUserActions orgUserActions;
    private final OrganisationUserMapper userMapper;
    private final OrganisationUserFieldService userFieldService;
    private final OrganisationRefreshTokenService refreshTokenService;
    private final OrganisationSessionService sessionService;
    private final OrganisationSessionSettingsService sessionSettingsService;
    private final AuthRiskService authRiskService;
    private final WebhookOutbox authWebhookEmitter;
    private final AuthAuditService audit;

    public OrgSessionIssuer(OrgJwtService orgJwtService, OrgKeyService orgKeyService,
                            OrgUserActions orgUserActions, OrganisationUserMapper userMapper,
                            OrganisationUserFieldService userFieldService,
                            OrganisationRefreshTokenService refreshTokenService,
                            OrganisationSessionService sessionService,
                            OrganisationSessionSettingsService sessionSettingsService,
                            AuthRiskService authRiskService, WebhookOutbox authWebhookEmitter,
                            AuthAuditService audit) {
        this.orgJwtService = orgJwtService;
        this.orgKeyService = orgKeyService;
        this.orgUserActions = orgUserActions;
        this.userMapper = userMapper;
        this.userFieldService = userFieldService;
        this.refreshTokenService = refreshTokenService;
        this.sessionService = sessionService;
        this.sessionSettingsService = sessionSettingsService;
        this.authRiskService = authRiskService;
        this.authWebhookEmitter = authWebhookEmitter;
        this.audit = audit;
    }

    /**
     * After a completed sign-in or registration: a new session, or a gated
     * token when the user still has a required action to take first.
     */
    public OrgAuthResponse signIn(OrganisationUser user, OrganisationClient client, RequestInfo request) {
        Organisation organisation = user.getOrganisation();
        if (orgUserActions.hasPendingGatingAction(user)) {
            return gated(user);
        }
        authWebhookEmitter.userSignedIn(user);
        refreshTokenService.enforceSessionLimit(organisation, user.getId(), client, user);
        // The same device (IP + user agent) keeps its session id.
        String sessionId = sessionService.findExistingSessionId(user.getId(), request.ip(), request.userAgent());
        if (sessionId == null) {
            sessionId = sessionService.newSessionId();
        }
        String refreshToken = refreshTokenService.issueWithClient(user,
                sessionSettingsService.refreshTokenTtl(organisation, client),
                client != null ? client.getClientKey() : null,
                request.ip(), request.userAgent(), sessionId, request.hostname());
        noteDevice(user, client, request.ip(), request.userAgent(), null);
        return session(user, refreshToken, client);
    }

    /** After a refresh-token rotation: new access token for the same session. */
    public OrgAuthResponse refreshed(OrganisationUser user, String refreshToken, OrganisationClient client,
                                     RequestInfo request) {
        noteDevice(user, client, request.ip(), request.userAgent(), request.hostname());
        return session(user, refreshToken, client);
    }

    /**
     * A required step blocks the session: an action token for the step
     * endpoints, and the steps (each with its message) instead of tokens.
     */
    public OrgAuthResponse gated(OrganisationUser user) {
        List<OrgAuthStep> steps = orgUserActions.steps(user);
        String gated = orgJwtService.generateGatedToken(
                user.getOrganisation(), OrgUserInput.contactIdentifier(user), user.getId(), OrgAuthStep.listed(steps));
        return pendingStep(gated, user, steps);
    }

    /** A sign-in step is open: the challenge token plus the action to take. */
    public OrgAuthResponse challenge(OrganisationUser user, LoginChallenge challenge) {
        // The challenge's step comes first and is marked as sent.
        List<OrgAuthStep> steps = new ArrayList<>(orgUserActions.steps(user, challenge));
        if (challenge != null) {
            OrgUserAction action = switch (challenge.purpose()) {
                case EMAIL_VERIFICATION -> OrgUserAction.VERIFY_EMAIL;
                case PHONE_VERIFICATION -> OrgUserAction.VERIFY_PHONE;
                default -> null;
            };
            for (int i = 0; i < steps.size(); i++) {
                OrgAuthStep step = steps.get(i);
                if (step.action() == action) {
                    steps.remove(i);
                    steps.add(0, new OrgAuthStep(step.action(), OrgAuthStep.Level.REQUIRED, step.reason(), null,
                            step.target(), true, step.start(), false));
                    break;
                }
            }
        }
        String token = orgJwtService.generateChallengeToken(
                user.getOrganisation(), OrgUserInput.contactIdentifier(user), user.getId(),
                OrgAuthStep.listed(steps));
        return pendingStep(token, user, steps);
    }

    private OrgAuthResponse pendingStep(String actionToken, OrganisationUser user, List<OrgAuthStep> steps) {
        return OrgAuthResponse.actionRequired(actionToken, OrgJwtService.ACTION_TOKEN_TTL.toSeconds(),
                userMapper.toResponse(user, userFieldService.readMetadata(user.getId())), steps);
    }

    private OrgAuthResponse session(OrganisationUser user, String refreshToken, OrganisationClient client) {
        Duration accessTtl = sessionSettingsService.accessTokenTtl(user.getOrganisation(), client);
        List<OrgAuthStep> steps = orgUserActions.steps(user);
        String accessToken = orgJwtService.generateAccessToken(
                user, orgKeyService.activeKey(user.getOrganisation()), accessTtl, OrgAuthStep.listed(steps));
        return OrgAuthResponse.authenticated(accessToken, refreshToken, accessTtl.toSeconds(),
                userMapper.toResponse(user, userFieldService.readMetadata(user.getId())), steps);
    }

    /** Records the device; a first sign-in from it is audited and, when the
     * client asks for it, announced by webhook. Never fails the sign-in. */
    private void noteDevice(OrganisationUser user, OrganisationClient client, String ip, String userAgent,
                            String hostname) {
        try {
            if (!authRiskService.recordDeviceAndCheckNew(user, ip, userAgent, hostname, null)) {
                return;
            }
            Organisation organisation = user.getOrganisation();
            audit.logPersisted(LogLevel.INFO, LogCategory.SECURITY, "ORG_LOGIN_NEW_DEVICE",
                    OrgUserInput.auditName(user), organisation.getSlug(), organisation.getId(),
                    "ip=" + (ip == null ? "?" : ip));
            if (client != null && (client.isNotifyNewDevice() || client.isNotifySuspiciousLogin())) {
                authWebhookEmitter.securityEvent(user, "USER_NEW_DEVICE",
                        "New device login" + (ip != null ? " from " + ip : ""));
            }
        } catch (RuntimeException e) {
            // A risk signal must not break authentication.
            log.warn("New-device check failed for org user {}: {}", user.getId(), e.toString());
        }
    }
}
