package com.nexxserve.nexxauth.service.orguser;

import com.nexxserve.nexxauth.service.orgauth.OrgStepEvents;
import com.nexxserve.nexxauth.dto.request.ChangePasswordRequest;
import com.nexxserve.nexxauth.dto.request.OrgTwoFactorRequest;
import com.nexxserve.nexxauth.entity.NotifyChannel;
import com.nexxserve.nexxauth.entity.NotifyChannelBlock;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.service.notify.NotifyChannelAvailability;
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

import java.util.Map;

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

    private final OrgStepEvents stepEvents;
    private final NotifyChannelAvailability availability;

    public OrganisationUserSelfService(OrgUserAccess access, OrganisationUserRepository userRepository,
                                       OrganisationUserMapper userMapper,
                                       OrganisationUserFieldService userFieldService,
                                       OrganisationAuthConfigService authConfigService,
                                       OrganisationRefreshTokenService refreshTokenService,
                                       PasswordEncoder passwordEncoder, AuthAuditService audit,
                                       WebhookOutbox authWebhookEmitter, OrgStepEvents stepEvents,
                                       NotifyChannelAvailability availability) {
        this.stepEvents = stepEvents;
        this.availability = availability;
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
        OrgStepEvents.Snapshot steps = OrgStepEvents.before(user);
        user.setTemporaryPassword(false);
        stepEvents.after(user, steps);
        userRepository.save(user);
        // Invalidate all other sessions so stolen tokens can't ride on the password change.
        refreshTokenService.revokeAllForUser(user.getId());
        authWebhookEmitter.userSessionRevoked(user, "PASSWORD_CHANGED");
        audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.ORG_PASSWORD_CHANGED,
                OrgUserInput.auditName(user), user.getOrganisation().getSlug(), user.getOrganisation().getId(), null);
        return user;
    }

    /**
     * The user's own two-step sign-in: every password sign-in also asks for a
     * code. Confirmed by the current password. Turning it on needs password
     * sign-in and a verified email or phone the organisation can send codes
     * to, so it cannot lock the user out; turning it off is always allowed.
     */
    @Transactional
    public OrganisationUserResponse setTwoFactor(String platformSlug, Long organisationId, OrgActor requester,
                                                 OrgTwoFactorRequest request) {
        OrganisationUser user = access.own(platformSlug, organisationId, requester);
        if (user.getPasswordHash() == null
                || !passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }
        boolean enable = Boolean.TRUE.equals(request.enabled());
        Organisation organisation = user.getOrganisation();
        if (enable && !user.isTwoFactorEnabled()) {
            if (!authConfigService.configOf(organisation).isPasswordEnabled()) {
                throw new BadRequestException("Two-step sign-in protects password sign-in, which this organisation does not use");
            }
            Map<NotifyChannel, NotifyChannelBlock> blocks = availability.forOrganisation(organisation);
            boolean reachable = (user.isEmailVerified() && NotifyChannelAvailability.canRequire(blocks, NotifyChannel.EMAIL))
                    || (user.isPhoneVerified() && NotifyChannelAvailability.canRequire(blocks, NotifyChannel.SMS));
            if (!reachable) {
                throw new BadRequestException("Verify an email address or phone number this organisation can send codes to first");
            }
        }
        if (user.isTwoFactorEnabled() != enable) {
            user.setTwoFactorEnabled(enable);
            user.bumpDataHash();
            userRepository.save(user);
            String event = enable ? AuthAuditService.ORG_TWO_FACTOR_ENABLED : AuthAuditService.ORG_TWO_FACTOR_DISABLED;
            audit.logPersisted(enable ? LogLevel.INFO : LogLevel.WARN, LogCategory.SECURITY, event,
                    OrgUserInput.auditName(user), organisation.getSlug(), organisation.getId(), null);
            authWebhookEmitter.securityEvent(user, enable ? "USER_TWO_FACTOR_ENABLED" : "USER_TWO_FACTOR_DISABLED",
                    "SELF");
        }
        return userMapper.toResponse(user, userFieldService.readMetadata(user.getId()));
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
