package com.nexxserve.nexxauth.service.orguser;

import java.util.HashSet;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.notify.AuthWebhookEmitter;
import com.nexxserve.nexxauth.service.organisation.OrganisationAuthConfigService;
import com.nexxserve.nexxauth.service.orgauth.OrganisationRefreshTokenService;
import com.nexxserve.nexxauth.dto.request.ChangePasswordRequest;
import com.nexxserve.nexxauth.dto.request.CreateOrganisationUserRequest;
import com.nexxserve.nexxauth.dto.request.UpdateOrganisationUserRequest;
import com.nexxserve.nexxauth.dto.request.UpdateOwnProfileRequest;
import com.nexxserve.nexxauth.dto.response.OrganisationUserResponse;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationRole;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.Permission;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.exception.InvalidCredentialsException;
import com.nexxserve.nexxauth.mapper.OrganisationUserMapper;
import com.nexxserve.nexxauth.repository.OrganisationRoleRepository;
import com.nexxserve.nexxauth.repository.OrganisationUserRepository;
import com.nexxserve.nexxauth.security.OrgActor;
import com.nexxserve.nexxauth.entity.UserLoginMethod;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Organisation users: managed data, no authentication. A person may exist in
 * several organisations (one row each) and never outside one. Roles are
 * assigned at the organisation level only; users never hold permissions
 * directly.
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
    private final PasswordEncoder passwordEncoder;
    private final AuthAuditService audit;
    private final AuthWebhookEmitter authWebhookEmitter;

    public OrganisationUserService(OrgUserAccess access, OrgIdentifierRules identifierRules,
                                   OrganisationUserRepository userRepository,
                                   OrganisationRoleRepository roleRepository,
                                   OrganisationUserMapper userMapper,
                                   OrganisationAuthConfigService authConfigService,
                                   OrganisationRefreshTokenService refreshTokenService,
                                   OrganisationUserFieldService userFieldService,
                                   PasswordEncoder passwordEncoder, AuthAuditService audit,
                                   AuthWebhookEmitter authWebhookEmitter) {
        this.access = access;
        this.identifierRules = identifierRules;
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.userMapper = userMapper;
        this.authConfigService = authConfigService;
        this.refreshTokenService = refreshTokenService;
        this.userFieldService = userFieldService;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
        this.authWebhookEmitter = authWebhookEmitter;
    }

    /**
     * Lists tenant users, including soft-deleted ones so administrators can see
     * accounts marked for deletion and restore them before the purge.
     *
     * @param status one of {@code all}, {@code active}, {@code deactivated} or
     *               {@code deleted}; null/blank means {@code all}
     * @param search free text matched against name, username, addresses and
     *               custom field values
     */
    @Transactional(readOnly = true)
    public List<OrganisationUserResponse> list(String platformSlug, Long organisationId,
                                               OrgActor requester, String status, String search) {
        Organisation organisation = access.forRead(platformSlug, organisationId, requester);
        List<OrganisationUser> users =
                userRepository.findByOrganisationIdOrderByCreatedAtAsc(organisation.getId());
        Map<Long, Map<String, String>> metadata = userFieldService
                .readMetadataByUserIds(users.stream().map(OrganisationUser::getId).toList());
        String wantedStatus = status == null || status.isBlank() ? "all" : status.toLowerCase(Locale.ROOT);
        String needle = search == null ? null : search.trim().toLowerCase(Locale.ROOT);
        return users.stream()
                .filter(user -> matchesStatus(user, wantedStatus))
                .filter(user -> matchesSearch(user, metadata.getOrDefault(user.getId(), Map.of()), needle))
                .map(user -> userMapper.toResponse(user, metadata.getOrDefault(user.getId(), Map.of())))
                .toList();
    }

    private static boolean matchesStatus(OrganisationUser user, String status) {
        return switch (status) {
            case "active" -> !user.isDeleted() && user.isEnabled();
            case "deactivated" -> !user.isDeleted() && !user.isEnabled();
            case "deleted" -> user.isDeleted();
            default -> true;
        };
    }

    private static boolean matchesSearch(OrganisationUser user, Map<String, String> metadata, String needle) {
        if (needle == null || needle.isBlank()) return true;
        return contains(user.getFirstName(), needle)
                || contains(user.getLastName(), needle)
                || contains(user.getUsername(), needle)
                || contains(user.getPrimaryEmail(), needle)
                || contains(user.getPrimaryPhone(), needle)
                || user.getEmails().stream().anyMatch(e -> contains(e.getEmail(), needle))
                || user.getPhones().stream().anyMatch(p -> contains(p.getPhone(), needle))
                || metadata.values().stream().anyMatch(value -> contains(value, needle));
    }

    private static boolean contains(String value, String needle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(needle);
    }

    @Transactional(readOnly = true)
    public OrganisationUserResponse get(String platformSlug, Long organisationId, Long userId,
                                        OrgActor requester) {
        Organisation organisation = access.forRead(platformSlug, organisationId, requester);
        OrganisationUser user = access.user(organisation, userId);
        return userMapper.toResponse(user, userFieldService.readMetadata(user.getId()));
    }

    /** Every org user can read their own profile, regardless of permissions. */
    @Transactional(readOnly = true)
    public OrganisationUserResponse me(String platformSlug, Long organisationId, OrgActor requester) {
        OrganisationUser user = access.own(platformSlug, organisationId, requester);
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
        if (request.temporaryPassword() != null) {
            user.setTemporaryPassword(request.temporaryPassword());
            revoked = request.temporaryPassword() && revokeSessions(user);
        }
        if (request.requireEmailVerificationAtNextLogin() != null) {
            user.setRequireEmailVerificationAtNextLogin(request.requireEmailVerificationAtNextLogin());
            revoked |= request.requireEmailVerificationAtNextLogin() && revokeSessions(user);
        }
        if (request.requirePhoneVerificationAtNextLogin() != null) {
            user.setRequirePhoneVerificationAtNextLogin(request.requirePhoneVerificationAtNextLogin());
            revoked |= request.requirePhoneVerificationAtNextLogin() && revokeSessions(user);
        }
        return revoked;
    }

    /** Ends every session of the user; always true, for the callers' bookkeeping. */
    private boolean revokeSessions(OrganisationUser user) {
        refreshTokenService.revokeAllForUser(user.getId());
        return true;
    }

    private static Set<Long> roleIdsOf(OrganisationUser user) {
        return user.getRoles().stream().map(OrganisationRole::getId).collect(Collectors.toSet());
    }

    /** Self-service password change (any org user, regardless of permissions).
     * Completes the CHANGE_PASSWORD action: the temporary flag is cleared so the
     * next login issues a full session. */
    @Transactional
    public void changePassword(String platformSlug, Long organisationId, OrgActor requester,
                               ChangePasswordRequest request) {
        OrganisationUser user = access.own(platformSlug, organisationId, requester);
        if (user.getPasswordHash() != null && !passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }
        authConfigService.setPassword(user, request.newPassword());
        user.setTemporaryPassword(false);
        userRepository.save(user);
        // Invalidate all other sessions so stolen tokens can't ride on the password change.
        refreshTokenService.revokeAllForUser(user.getId());
        authWebhookEmitter.userSessionRevoked(user, "PASSWORD_CHANGED");
        audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.ORG_PASSWORD_CHANGED,
                OrgUserInput.auditName(user), user.getOrganisation().getSlug(), user.getOrganisation().getId(), null);
    }

    /** Self-service partial profile update (any org user, regardless of
     * permissions). Used to complete the UPDATE_PROFILE action, e.g. filling
     * values for required organisation user fields. */
    @Transactional
    public OrganisationUserResponse updateOwnProfile(String platformSlug, Long organisationId,
                                                     OrgActor requester, UpdateOwnProfileRequest request) {
        OrganisationUser user = access.own(platformSlug, organisationId, requester);
        if (request.firstName() != null) {
            user.setFirstName(request.firstName());
        }
        if (request.lastName() != null) {
            // Blank clears the (now optional) last name.
            user.setLastName(OrgUserInput.name(request.lastName()));
        }
        if (request.metadata() != null) {
            userFieldService.setMetadata(user, request.metadata());
        }
        user.bumpDataHash();
        return userMapper.toResponse(userRepository.save(user), userFieldService.readMetadata(user.getId()));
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
