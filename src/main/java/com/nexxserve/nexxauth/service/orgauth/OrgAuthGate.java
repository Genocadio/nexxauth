package com.nexxserve.nexxauth.service.orgauth;

import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.orguser.OrgUserInput;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationClient;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.RoleRestrictionMode;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.exception.ResourceNotFoundException;
import com.nexxserve.nexxauth.mapper.OrganisationClientMapper;
import com.nexxserve.nexxauth.repository.OrganisationClientRepository;
import com.nexxserve.nexxauth.repository.OrganisationRepository;
import com.nexxserve.nexxauth.util.RequestInfo;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;

/**
 * Entry checks shared by the public organisation auth endpoints: which client
 * and organisation a request is for, and whether that client lets it
 * register, sign in or delete an account (captcha, network policy, per-client
 * switches, role restrictions).
 */
@Component
public class OrgAuthGate {

    /** What the caller is trying to do, for the per-client switches. */
    public enum Action { REGISTER, LOGIN, DELETE_ACCOUNT }

    private final OrganisationClientRepository clientRepository;
    private final OrganisationRepository organisationRepository;
    private final OrganisationClientMapper clientMapper;
    private final AuthAuditService audit;
    private final AuthRiskService authRiskService;
    private final CaptchaVerificationService captchaVerificationService;

    public OrgAuthGate(OrganisationClientRepository clientRepository,
                       OrganisationRepository organisationRepository,
                       OrganisationClientMapper clientMapper,
                       AuthAuditService audit,
                       AuthRiskService authRiskService,
                       CaptchaVerificationService captchaVerificationService) {
        this.clientRepository = clientRepository;
        this.organisationRepository = organisationRepository;
        this.clientMapper = clientMapper;
        this.audit = audit;
        this.authRiskService = authRiskService;
        this.captchaVerificationService = captchaVerificationService;
    }

    /** The client named by {@code X-Client-Id}, or null (none or unknown). */
    public OrganisationClient client(String clientId) {
        if (clientId == null || clientId.isBlank()) return null;
        return clientRepository.findByClientKey(clientId.trim()).orElse(null);
    }

    /** Register / sign-in admission: captcha when the client requires one,
     * the client's network policy, and its register/login switch. */
    public void admit(OrganisationClient client, Action action, String captchaToken, RequestInfo request) {
        if (client != null && client.isCaptchaRequired()) {
            captchaVerificationService.verifyRequired(captchaToken, request.ip());
        }
        authRiskService.enforceClientNetworkPolicy(client, request.ip(), request.countryCode());
        requireAllowed(client, action);
    }

    /** The client's own switch for {@code action}. Account deletion
     * re-authenticates like a sign-in, so it follows the login switch. */
    public void requireAllowed(OrganisationClient client, Action action) {
        if (client == null) return;
        boolean allowed = action == Action.REGISTER ? client.isAllowRegister() : client.isAllowLogin();
        if (allowed) return;
        Organisation organisation = client.getOrganisation();
        String event = action == Action.REGISTER
                ? AuthAuditService.ORG_REGISTER_FAILURE : AuthAuditService.ORG_LOGIN_FAILURE;
        String name = action.name().toLowerCase(Locale.ROOT);
        audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, event, null,
                organisation.getSlug(), organisation.getId(), "client_blocked_" + name);
        throw new BadRequestException(switch (action) {
            case REGISTER -> "Registration is not allowed from this client";
            case LOGIN -> "Login is not allowed from this client";
            case DELETE_ACCOUNT -> "Account deletion is not allowed from this client";
        });
    }

    /** The organisation of the request: the client's, else {@code organisationId}
     * (portal flow). Must belong to the platform in the URL. */
    public Organisation organisation(String platformSlug, OrganisationClient client, Long organisationId) {
        if (client != null) {
            Organisation organisation = client.getOrganisation();
            if (!organisation.isOnPlatform(platformSlug)) {
                throw ResourceNotFoundException.of("Organisation", organisation.getId());
            }
            return organisation;
        }
        if (organisationId != null) {
            Organisation organisation = organisationRepository.findById(organisationId)
                    .orElseThrow(() -> ResourceNotFoundException.of("Organisation", organisationId));
            if (!organisation.isOnPlatform(platformSlug)) {
                throw ResourceNotFoundException.of("Organisation", organisationId);
            }
            return organisation;
        }
        throw new BadRequestException("X-Client-Id header or organisationId is required");
    }

    /**
     * The client's role restriction, once the user is known:
     * {@code ALLOWLIST} admits only holders of a listed role, {@code BLOCKLIST}
     * refuses holders of a listed role, {@code NONE} admits everyone.
     */
    public void requireRoleAllowed(OrganisationClient client, OrganisationUser user) {
        if (client == null) return;
        RoleRestrictionMode mode = client.getRoleRestrictionMode();
        if (mode == null || mode == RoleRestrictionMode.NONE) return;
        Set<String> listed = clientMapper.splitRoles(client.getAllowedRoles());
        if (listed.isEmpty()) return;

        boolean holdsListedRole = user.getRoles().stream().anyMatch(role -> listed.contains(role.getName()));
        boolean blocked = switch (mode) {
            case ALLOWLIST -> !holdsListedRole;
            case BLOCKLIST -> holdsListedRole;
            case NONE -> false;
        };
        if (blocked) {
            Organisation organisation = user.getOrganisation();
            audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, AuthAuditService.ORG_LOGIN_FAILURE,
                    OrgUserInput.auditName(user), organisation.getSlug(), organisation.getId(),
                    "role_not_allowed_" + mode.name().toLowerCase(Locale.ROOT));
            throw new BadRequestException("Your role is not permitted to authenticate from this client");
        }
    }
}
