package com.nexxserve.nexxauth.service.orguser;

import java.util.HashSet;
import com.nexxserve.nexxauth.service.orgauth.OrgStepEvents;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.webhook.WebhookOutbox;
import com.nexxserve.nexxauth.service.organisation.OrganisationAuthConfigService;
import com.nexxserve.nexxauth.service.orgauth.OrganisationRefreshTokenService;
import com.nexxserve.nexxauth.dto.request.CreateOrganisationUserRequest;
import com.nexxserve.nexxauth.dto.request.UpdateOrganisationUserRequest;
import com.nexxserve.nexxauth.dto.response.OrganisationUserResponse;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationRole;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.Permission;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.mapper.OrganisationUserMapper;
import com.nexxserve.nexxauth.repository.OrganisationRoleRepository;
import com.nexxserve.nexxauth.repository.OrganisationUserRepository;
import com.nexxserve.nexxauth.security.OrgActor;
import com.nexxserve.nexxauth.entity.UserLoginMethod;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * Organisation users as administrators manage them: create, read one, update.
 * A person may exist in several organisations (one row each) and never outside
 * one. Roles are assigned at the organisation level only; users never hold
 * permissions directly. Listing is {@link OrganisationUserDirectory}; a user's
 * own profile and password are {@link OrganisationUserSelfService}.
 */
@Service
public class OrganisationUserService {

    private final OrgUserAccess access;
    private final OrgIdentifierRules identifierRules;
    private final OrganisationUserRepository userRepository;
    private final OrganisationRoleRepository roleRepository;
    private final OrganisationUserMapper userMapper;
    private final OrganisationAuthConfigService authConfigService;
    private final OrganisationRefreshTokenService refreshTokenService;
    private final OrganisationUserFieldService userFieldService;
    private final AuthAuditService audit;
    private final WebhookOutbox authWebhookEmitter;

    private final OrgStepEvents stepEvents;

    public OrganisationUserService(OrgUserAccess access, OrgIdentifierRules identifierRules,
                                   OrganisationUserRepository userRepository,
                                   OrganisationRoleRepository roleRepository,
                                   OrganisationUserMapper userMapper,
                                   OrganisationAuthConfigService authConfigService,
                                   OrganisationRefreshTokenService refreshTokenService,
                                   OrganisationUserFieldService userFieldService,
                                   AuthAuditService audit,
                                   WebhookOutbox authWebhookEmitter, OrgStepEvents stepEvents) {
        this.stepEvents = stepEvents;
        this.access = access;
        this.identifierRules = identifierRules;
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.userMapper = userMapper;
        this.authConfigService = authConfigService;
        this.refreshTokenService = refreshTokenService;
        this.userFieldService = userFieldService;
        this.audit = audit;
        this.authWebhookEmitter = authWebhookEmitter;
    }

    @Transactional(readOnly = true)
    public OrganisationUserResponse get(String platformSlug, Long organisationId, Long userId,
                                        OrgActor requester) {
        Organisation organisation = access.forRead(platformSlug, organisationId, requester);
        OrganisationUser user = access.user(organisation, userId);
        return userMapper.toResponse(user, userFieldService.readMetadata(user.getId()));
    }

    @Transactional
    public OrganisationUserResponse create(String platformSlug, Long organisationId, OrgActor requester,
                                           CreateOrganisationUserRequest request) {
        Organisation organisation = access.forWrite(platformSlug, organisationId, requester, Permission.ORGANISATION_USER_CREATE);
        String email = OrgUserInput.email(request.email());
        String username = OrgUserInput.username(request.username());
        String phone = OrgUserInput.phone(request.phone());

        // Admin-created users may be placeholders without a username or phone
        // (they simply cannot log in until one is added); email is still
        // enforced when it is the required login identifier, mirroring the
        // legacy email-as-username rule.
        if (organisation.isEmailRequired() && email == null) {
            throw new BadRequestException("Email is required for this organisation");
        }
        identifierRules.requireFree(organisation, email, username, phone, null);

        OrganisationUser user = newUser(organisation, request, email, username, phone);
        OrganisationUser saved = userRepository.save(user);
        if (request.metadata() != null) {
            userFieldService.setMetadata(saved, request.metadata());
        }
        saved.bumpDataHash();
        if (request.password() != null && !request.password().isBlank()) {
            // A user created with a password gets the org's default auth type
            // (PASSWORD) and can log in; without one they have no auth yet.
            authConfigService.setPassword(saved, request.password());
            // A temporary password (set by the platform user) makes the user
            // change it at first login (CHANGE_PASSWORD action).
            saved.setTemporaryPassword(Boolean.TRUE.equals(request.temporaryPassword()));
        }
        audit.logPersisted(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.ORG_USER_CREATED,
                OrgUserInput.auditName(saved), organisation.getSlug(), organisation.getId(), null);
        return userMapper.toResponse(saved, userFieldService.readMetadata(saved.getId()));
    }

    /**
     * The unsaved user of a create request. A user created with no password is
     * a placeholder: PASSWORD with no hash is no usable credential, so it stays
     * inert until an admin configures it. Removing the password of a live user
     * is different: that switches them to OTP so they can still sign in.
     */
    private OrganisationUser newUser(Organisation organisation, CreateOrganisationUserRequest request,
                                     String email, String username, String phone) {
        OrganisationUser user = userMapper.toEntity(request);
        user.setOrganisation(organisation);
        user.setUsername(username);
        user.setLastName(OrgUserInput.name(request.lastName()));
        if (email != null) {
            user.addEmail(email, true, null);
        }
        if (phone != null) {
            user.addPhone(phone, true, null);
        }
        if (request.roleIds() != null) {
            user.setRoles(resolveRoles(organisation, request.roleIds()));
        }
        boolean hasPassword = request.password() != null && !request.password().isBlank();
        if (request.loginMethod() != null) {
            user.setLoginMethod(request.loginMethod());
        } else if (!hasPassword) {
            user.setLoginMethod(UserLoginMethod.PASSWORD);
        }
        return user;
    }

    @Transactional
    public OrganisationUserResponse update(String platformSlug, Long organisationId, Long userId,
                                           OrgActor requester, UpdateOrganisationUserRequest request) {
        Organisation organisation = access.forWrite(platformSlug, organisationId, requester, Permission.ORGANISATION_USER_UPDATE);
        // A soft-deleted account is hidden from normal lookups, but an explicit
        // `enabled: true` is how admins restore one: it must clear deleted_at,
        // not just flip the flag (which would still block sign-in).
        OrganisationUser user = Boolean.TRUE.equals(request.enabled())
                ? access.anyUser(organisation, userId)
                : access.user(organisation, userId);

        applyProfile(user, request.firstName(), request.lastName());
        applyIdentifiers(organisation, user, request);
        Set<Long> previousRoleIds = roleIdsOf(user);
        if (request.roleIds() != null) {
            user.setRoles(resolveRoles(organisation, request.roleIds()));
        }
        // Each step answers whether it ended the user's sessions.
        boolean revoked = applyEnabled(organisation, user, request.enabled());
        revoked |= applyCredentials(organisation, user, request);
        revoked |= applySignInRequirements(user, request);
        applyTwoFactor(organisation, user, request.twoFactorEnabled());
        if (request.metadata() != null) {
            userFieldService.setMetadata(user, request.metadata());
        }
        user.bumpDataHash();
        OrganisationUser saved = userRepository.save(user);

        Set<Long> newRoleIds = roleIdsOf(saved);
        boolean rolesChanged = !previousRoleIds.equals(newRoleIds);
        if (rolesChanged) {
            audit.logPersisted(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.ORG_USER_ROLES_CHANGED,
                    OrgUserInput.auditName(saved), organisation.getSlug(), organisation.getId(), "roles=" + newRoleIds);
        }
        audit.logPersisted(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.ORG_USER_UPDATED,
                OrgUserInput.auditName(saved), organisation.getSlug(), organisation.getId(), null);
        if (revoked || rolesChanged) {
            authWebhookEmitter.userSessionRevoked(saved, "USER_UPDATED");
        }
        return userMapper.toResponse(saved, userFieldService.readMetadata(saved.getId()));
    }

    private static void applyProfile(OrganisationUser user, String firstName, String lastName) {
        if (firstName != null) {
            user.setFirstName(firstName);
        }
        if (lastName != null) {
            // Blank clears the (optional) last name.
            user.setLastName(OrgUserInput.name(lastName));
        }
    }

    /** Email, username and phone: each given one is normalized, checked against
     * the organisation's requirements and for uniqueness, then set (blank clears). */
    private void applyIdentifiers(Organisation organisation, OrganisationUser user,
                                  UpdateOrganisationUserRequest request) {
        if (request.email() != null) {
            String email = OrgUserInput.email(request.email());
            requirePresent(organisation.isEmailRequired(), email, "Email");
            identifierRules.requireFree(organisation, email, user.getUsername(), user.getPrimaryPhone(), user);
            if (email == null) user.getEmails().clear(); else user.addEmail(email, true, null);
        }
        if (request.username() != null) {
            String username = OrgUserInput.username(request.username());
            requirePresent(organisation.isUsernameRequired(), username, "Username");
            identifierRules.requireFree(organisation, user.getPrimaryEmail(), username, user.getPrimaryPhone(), user);
            user.setUsername(username);
        }
        if (request.phone() != null) {
            String phone = OrgUserInput.phone(request.phone());
            requirePresent(organisation.isPhoneRequired(), phone, "Phone");
            identifierRules.requireFree(organisation, user.getPrimaryEmail(), user.getUsername(), phone, user);
            if (phone == null) user.getPhones().clear(); else user.addPhone(phone, true, null);
        }
    }

    private static void requirePresent(boolean required, String value, String label) {
        if (required && value == null) {
            throw new BadRequestException(label + " is required for this organisation");
        }
    }

    /** Restores a soft-deleted account, or enables / disables a live one. */
    private boolean applyEnabled(Organisation organisation, OrganisationUser user, Boolean enabled) {
        if (Boolean.TRUE.equals(enabled) && user.isDeleted()) {
            user.restore();
            audit.logPersisted(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.ORG_USER_ENABLED,
                    OrgUserInput.auditName(user), organisation.getSlug(), organisation.getId(), "restore_from_deletion");
            return false;
        }
        if (enabled == null || enabled == user.isEnabled()) {
            return false;
        }
        user.setEnabled(enabled);
        audit.logPersisted(LogLevel.INFO, LogCategory.USER_MANAGEMENT,
                enabled ? AuthAuditService.ORG_USER_ENABLED : AuthAuditService.ORG_USER_DISABLED,
                OrgUserInput.auditName(user), organisation.getSlug(), organisation.getId(), null);
        return !enabled && revokeSessions(user);
    }

    /** Login method and password. Either change ends every session. */
    private boolean applyCredentials(Organisation organisation, OrganisationUser user,
                                     UpdateOrganisationUserRequest request) {
        boolean revoked = false;
        UserLoginMethod previousLoginMethod = user.getLoginMethod();
        if (request.loginMethod() != null) {
            user.setLoginMethod(request.loginMethod());
        }
        if (request.password() != null) {
            if (request.password().isBlank()) {
                authConfigService.clearAuth(user);
                // "Remove password" means "sign in with a code" unless the same
                // request picked a login method (applied above).
                if (request.loginMethod() == null) {
                    user.setLoginMethod(UserLoginMethod.OTP);
                }
            } else {
                authConfigService.setPassword(user, request.password());
            }
            revoked = revokeSessions(user);
            audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, AuthAuditService.ORG_USER_PASSWORD_RESET,
                    OrgUserInput.auditName(user), organisation.getSlug(), organisation.getId(), null);
        }
        if (previousLoginMethod != null && previousLoginMethod != user.getLoginMethod()) {
            // A session must not stay valid under the old sign-in rules.
            revoked = revokeSessions(user);
            audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, AuthAuditService.ORG_USER_LOGIN_METHOD_CHANGED,
                    OrgUserInput.auditName(user), organisation.getSlug(), organisation.getId(),
                    previousLoginMethod.name() + " -> " + user.getLoginMethod().name());
        }
        if (user.getLoginMethod() != null && !user.getLoginMethod().allowsPassword()
                && user.getPasswordHash() != null) {
            // A code-only account keeps no password that a replayed request could use.
            authConfigService.clearAuth(user);
        }
        return revoked;
    }

    /** Temporary password and "verify at next login": turning one on ends every
     * session so the next sign-in goes through it. */
    private boolean applySignInRequirements(OrganisationUser user, UpdateOrganisationUserRequest request) {
        boolean revoked = false;
        OrgStepEvents.Snapshot steps = OrgStepEvents.before(user);
        try {
            revoked = applyRequirements(user, request);
        } finally {
            stepEvents.after(user, steps);
        }
        return revoked;
    }

    private boolean applyRequirements(OrganisationUser user, UpdateOrganisationUserRequest request) {
        boolean revoked = false;
        if (request.temporaryPassword() != null) {
            user.setTemporaryPassword(request.temporaryPassword());
            revoked = request.temporaryPassword() && revokeSessions(user);
        }
        if (request.requireEmailVerificationAtNextLogin() != null) {
            user.setRequireEmailVerificationAtNextLogin(request.requireEmailVerificationAtNextLogin());
            user.setEmailVerificationDueAt(null); // an administrator's request applies now
            revoked |= request.requireEmailVerificationAtNextLogin() && revokeSessions(user);
        }
        if (request.requirePhoneVerificationAtNextLogin() != null) {
            user.setRequirePhoneVerificationAtNextLogin(request.requirePhoneVerificationAtNextLogin());
            user.setPhoneVerificationDueAt(null);
            revoked |= request.requirePhoneVerificationAtNextLogin() && revokeSessions(user);
        }
        return revoked;
    }

    /** An administrator may turn a user's two-step sign-in off, never on: that is the user's choice. */
    private void applyTwoFactor(Organisation organisation, OrganisationUser user, @Nullable Boolean enabled) {
        if (enabled == null || enabled == user.isTwoFactorEnabled()) {
            return;
        }
        if (enabled) {
            throw new BadRequestException("Only the user can turn on two-step sign-in");
        }
        user.setTwoFactorEnabled(false);
        audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, AuthAuditService.ORG_TWO_FACTOR_DISABLED,
                OrgUserInput.auditName(user), organisation.getSlug(), organisation.getId(), "by=administrator");
        authWebhookEmitter.securityEvent(user, "USER_TWO_FACTOR_DISABLED", "ADMIN");
    }

    /** Ends every session of the user; always true, for the callers' bookkeeping. */
    private boolean revokeSessions(OrganisationUser user) {
        refreshTokenService.revokeAllForUser(user.getId());
        return true;
    }

    private static Set<Long> roleIdsOf(OrganisationUser user) {
        return user.getRoles().stream().map(OrganisationRole::getId).collect(Collectors.toSet());
    }

    private Set<OrganisationRole> resolveRoles(Organisation organisation, Set<Long> roleIds) {
        Set<OrganisationRole> roles = new HashSet<>();
        if (!roleIds.isEmpty()) {
            Set<OrganisationRole> found = roleRepository.findByIdInAndOrganisationId(roleIds, organisation.getId());
            if (found.size() != roleIds.size()) {
                throw new BadRequestException("One or more roles do not belong to this organisation");
            }
            roles.addAll(found);
        }
        return roles;
    }
}
