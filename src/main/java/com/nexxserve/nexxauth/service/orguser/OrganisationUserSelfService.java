package com.nexxserve.nexxauth.service.orguser;

import com.nexxserve.nexxauth.dto.request.ChangePasswordRequest;
import com.nexxserve.nexxauth.dto.request.UpdateOwnProfileRequest;
import com.nexxserve.nexxauth.dto.response.OrganisationUserResponse;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.exception.InvalidCredentialsException;
import com.nexxserve.nexxauth.mapper.OrganisationUserMapper;
import com.nexxserve.nexxauth.repository.OrganisationUserRepository;
import com.nexxserve.nexxauth.security.OrgActor;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.organisation.OrganisationAuthConfigService;
import com.nexxserve.nexxauth.service.orgauth.OrganisationRefreshTokenService;
import com.nexxserve.nexxauth.service.webhook.WebhookOutbox;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What any org user may do with their own account, whatever their permissions: read it, edit it, change its password. */
@Service
public class OrganisationUserSelfService {

    private final OrgUserAccess access;
    private final OrganisationUserRepository userRepository;
    private final OrganisationUserMapper userMapper;
    private final OrganisationUserFieldService userFieldService;
    private final OrganisationAuthConfigService authConfigService;
    private final OrganisationRefreshTokenService refreshTokenService;
    private final PasswordEncoder passwordEncoder;
    private final AuthAuditService audit;
    private final WebhookOutbox authWebhookEmitter;

    public OrganisationUserSelfService(OrgUserAccess access, OrganisationUserRepository userRepository,
                                       OrganisationUserMapper userMapper,
                                       OrganisationUserFieldService userFieldService,
                                       OrganisationAuthConfigService authConfigService,
                                       OrganisationRefreshTokenService refreshTokenService,
                                       PasswordEncoder passwordEncoder, AuthAuditService audit,
                                       WebhookOutbox authWebhookEmitter) {
        this.access = access;
        this.userRepository = userRepository;
        this.userMapper = userMapper;
        this.userFieldService = userFieldService;
        this.authConfigService = authConfigService;
        this.refreshTokenService = refreshTokenService;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
        this.authWebhookEmitter = authWebhookEmitter;
    }

    /** Every org user can read their own profile, regardless of permissions. */
    @Transactional(readOnly = true)
    public OrganisationUserResponse me(String platformSlug, Long organisationId, OrgActor requester) {
        OrganisationUser user = access.own(platformSlug, organisationId, requester);
        return userMapper.toResponse(user, userFieldService.readMetadata(user.getId()));
    }

    /** Self-service password change (any org user, regardless of permissions).
     * Completes the CHANGE_PASSWORD action: the temporary flag is cleared so the
     * next login issues a full session. */
    @Transactional
    public OrganisationUser changePassword(String platformSlug, Long organisationId, OrgActor requester,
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
        return user;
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
}
