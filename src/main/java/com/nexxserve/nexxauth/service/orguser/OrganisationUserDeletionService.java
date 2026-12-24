package com.nexxserve.nexxauth.service.orguser;

import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.notify.AuthWebhookEmitter;
import com.nexxserve.nexxauth.service.orgauth.OrganisationRefreshTokenService;
import com.nexxserve.nexxauth.service.verification.OrganisationVerificationService;
import com.nexxserve.nexxauth.dto.request.DeleteOwnAccountRequest;
import com.nexxserve.nexxauth.dto.response.OrganisationUserResponse;
import com.nexxserve.nexxauth.dto.response.VerificationRequestResponse;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.Permission;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.exception.InvalidCredentialsException;
import com.nexxserve.nexxauth.mapper.OrganisationUserMapper;
import com.nexxserve.nexxauth.repository.LogEntryRepository;
import com.nexxserve.nexxauth.repository.OrganisationUserRepository;
import com.nexxserve.nexxauth.repository.OrganisationVerificationTokenRepository;
import com.nexxserve.nexxauth.security.OrgActor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Deleting organisation users: by an administrator or by the user themself
 * (soft delete, all sessions revoked), restoring within the grace period, and
 * the nightly purge that erases accounts deleted for longer than 30 days.
 */
@Service
public class OrganisationUserDeletionService {

    private final OrgUserAccess access;
    private final OrganisationUserRepository userRepository;
    private final OrganisationVerificationTokenRepository verificationTokenRepository;
    private final LogEntryRepository logEntryRepository;
    private final OrganisationRefreshTokenService refreshTokenService;
    private final OrganisationVerificationService verificationService;
    private final OrganisationUserMapper userMapper;
    private final OrganisationUserFieldService userFieldService;
    private final PasswordEncoder passwordEncoder;
    private final AuthWebhookEmitter authWebhookEmitter;
    private final AuthAuditService audit;

    public OrganisationUserDeletionService(OrgUserAccess access, OrganisationUserRepository userRepository,
                                           OrganisationVerificationTokenRepository verificationTokenRepository,
                                           LogEntryRepository logEntryRepository,
                                           OrganisationRefreshTokenService refreshTokenService,
                                           OrganisationVerificationService verificationService,
                                           OrganisationUserMapper userMapper,
                                           OrganisationUserFieldService userFieldService,
                                           PasswordEncoder passwordEncoder,
                                           AuthWebhookEmitter authWebhookEmitter, AuthAuditService audit) {
        this.access = access;
        this.userRepository = userRepository;
        this.verificationTokenRepository = verificationTokenRepository;
        this.logEntryRepository = logEntryRepository;
        this.refreshTokenService = refreshTokenService;
        this.verificationService = verificationService;
        this.userMapper = userMapper;
        this.userFieldService = userFieldService;
        this.passwordEncoder = passwordEncoder;
        this.authWebhookEmitter = authWebhookEmitter;
        this.audit = audit;
    }

    @Transactional
    public void delete(String platformSlug, Long organisationId, Long userId, OrgActor requester) {
        Organisation organisation = access.forWrite(platformSlug, organisationId, requester, Permission.ORGANISATION_USER_DELETE);
        OrganisationUser user = access.user(organisation, userId);
        softDelete(user, organisation, "soft_deleted");
    }
    /** Sends the re-authentication code used by self-service account deletion. */
    @Transactional
    public VerificationRequestResponse requestDeletionCode(String platformSlug, Long organisationId,
                                                           OrgActor requester, VerificationChannel channel) {
        OrganisationUser user = access.own(platformSlug, organisationId, requester);
        if (user.isDeleted()) {
            throw new BadRequestException("Account is already deleted");
        }
        return verificationService.requestDeletionCode(user.getOrganisation(), user, channel);
    }
    /**
     * Self-service account deletion. The access token only identifies the
     * caller; the password or a one-time code sent to one of their own
     * addresses is what authorises the deletion.
     */
    @Transactional
    public void deleteOwnAccount(String platformSlug, Long organisationId, OrgActor requester,
                                 DeleteOwnAccountRequest request) {
        OrganisationUser user = access.own(platformSlug, organisationId, requester);
        if (user.isDeleted()) {
            throw new BadRequestException("Account is already deleted");
        }
        if (request == null || (request.passwordValue() == null && request.codeValue() == null)) {
            throw new BadRequestException("Password or verification code is required to delete your account");
        }
        try {
            if (request.passwordValue() != null) {
                if (user.getPasswordHash() == null
                        || !passwordEncoder.matches(request.passwordValue(), user.getPasswordHash())) {
                    throw new InvalidCredentialsException();
                }
            } else {
                verificationService.verifyDeletionCode(user.getOrganisation(), user,
                        request.resolvedChannel(), request.codeValue());
            }
        } catch (InvalidCredentialsException e) {
            audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, AuthAuditService.ORG_LOGIN_FAILURE,
                    OrgUserInput.auditName(user), user.getOrganisation().getSlug(), user.getOrganisation().getId(),
                    "self_delete_invalid_credentials");
            throw e;
        }
        softDelete(user, user.getOrganisation(), "self_service_soft_delete");
    }
    /** Admin undo of a soft delete: clears the scheduled purge and restores
     * sign-in. The account's old sessions remain revoked. */
    @Transactional
    public OrganisationUserResponse restore(String platformSlug, Long organisationId, Long userId,
                                            OrgActor requester) {
        Organisation organisation = access.forWrite(platformSlug, organisationId, requester, Permission.ORGANISATION_USER_UPDATE);
        OrganisationUser user = access.anyUser(organisation, userId);
        if (!user.isDeleted()) {
            throw new BadRequestException("Account is not marked for deletion");
        }
        user.restore();
        userRepository.save(user);
        audit.logPersisted(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.ORG_USER_ENABLED,
                OrgUserInput.auditName(user), organisation.getSlug(), organisation.getId(), "restore_from_deletion");
        return userMapper.toResponse(user, userFieldService.readMetadata(user.getId()));
    }
    private void softDelete(OrganisationUser user, Organisation organisation, String detail) {
        user.markDeleted();
        userRepository.save(user);
        refreshTokenService.revokeAllForUser(user.getId());
        authWebhookEmitter.userSessionRevoked(user, "USER_DELETED");
        audit.logPersisted(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.ORG_USER_DELETED,
                OrgUserInput.auditName(user), organisation.getSlug(), organisation.getId(), detail);
    }
    /** Nightly maintenance: permanently purge accounts that have been soft-deleted for > 30 days. */
    @Transactional
    public int purgeExpiredSoftDeletedUsers(Instant cutoff) {
        List<OrganisationUser> expired = userRepository.findAllByDeletedAtBefore(cutoff);
        for (OrganisationUser user : expired) {
            Organisation organisation = user.getOrganisation();
            String pseudonym = "redacted-user-" + user.getId();
            redactPii(user, organisation.getId(), pseudonym);
            // Do not re-introduce the identifier we just removed: this audit
            // entry is about the purge itself, not about the person.
            audit.logPersisted(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.ORG_USER_DELETED,
                    "system", organisation.getSlug(), organisation.getId(),
                    "30_day_purge user_id=" + user.getId());
            userRepository.delete(user);
        }
        return expired.size();
    }
    /**
     * Erasure also covers data that outlives the user row: audit entries are
     * never deleted, and verification tokens are detached by an ON DELETE SET
     * NULL foreign key. Replace identifiers there with a stable pseudonym.
     */
    private void redactPii(OrganisationUser user, Long organisationId, String pseudonym) {
        verificationTokenRepository.redactForUser(user.getId(), "redacted");
        Set<String> identifiers = new HashSet<>();
        if (user.getUsername() != null && !user.getUsername().isBlank()) identifiers.add(user.getUsername());
        if (user.getPrimaryEmail() != null && !user.getPrimaryEmail().isBlank()) identifiers.add(user.getPrimaryEmail());
        if (user.getPrimaryPhone() != null && !user.getPrimaryPhone().isBlank()) identifiers.add(user.getPrimaryPhone());
        for (String identifier : identifiers) {
            logEntryRepository.redactActor(organisationId, identifier, pseudonym);
            logEntryRepository.redactDetail(organisationId, identifier, "redacted");
        }
    }
}
