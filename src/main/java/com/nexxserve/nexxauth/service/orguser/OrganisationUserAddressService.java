package com.nexxserve.nexxauth.service.orguser;

import com.nexxserve.nexxauth.service.orgauth.OrgStepEvents;
import com.nexxserve.nexxauth.entity.NotifyChannel;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.notify.NotifyChannelAvailability;
import com.nexxserve.nexxauth.service.verification.OrgVerificationCodes;
import com.nexxserve.nexxauth.service.verification.OrganisationVerificationService;
import com.nexxserve.nexxauth.dto.request.AddUserEmailRequest;
import com.nexxserve.nexxauth.dto.request.AddUserPhoneRequest;
import com.nexxserve.nexxauth.dto.request.SendPasswordResetRequest;
import com.nexxserve.nexxauth.dto.request.SendUserVerificationRequest;
import com.nexxserve.nexxauth.dto.response.OrganisationUserResponse;
import com.nexxserve.nexxauth.dto.response.VerificationRequestResponse;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.OrganisationUserEmail;
import com.nexxserve.nexxauth.entity.OrganisationUserPhone;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationPurpose;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.exception.ConflictException;
import com.nexxserve.nexxauth.exception.ResourceNotFoundException;
import com.nexxserve.nexxauth.mapper.OrganisationUserMapper;
import com.nexxserve.nexxauth.repository.OrganisationUserEmailRepository;
import com.nexxserve.nexxauth.repository.OrganisationUserPhoneRepository;
import com.nexxserve.nexxauth.repository.OrganisationUserRepository;
import com.nexxserve.nexxauth.security.OrgActor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * A user's email addresses and phone numbers: adding, removing and choosing
 * the primary one, and the administrator actions on them (sending a
 * verification or password reset, marking verified by hand).
 */
@Service
public class OrganisationUserAddressService {

    private final OrgUserAccess access;
    private final OrganisationUserRepository userRepository;
    private final OrganisationUserEmailRepository emailRepository;
    private final OrganisationUserPhoneRepository phoneRepository;
    private final OrganisationUserMapper userMapper;
    private final OrganisationUserFieldService userFieldService;
    private final OrganisationVerificationService verificationService;
    private final AuthAuditService audit;
    private final OrgVerificationCodes codes;
    private final NotifyChannelAvailability availability;

    private final OrgStepEvents stepEvents;

    public OrganisationUserAddressService(OrgUserAccess access, OrganisationUserRepository userRepository,
                                          OrganisationUserEmailRepository emailRepository,
                                          OrganisationUserPhoneRepository phoneRepository,
                                          OrganisationUserMapper userMapper,
                                          OrganisationUserFieldService userFieldService,
                                          OrganisationVerificationService verificationService,
                                          AuthAuditService audit, OrgVerificationCodes codes,
                                          NotifyChannelAvailability availability, OrgStepEvents stepEvents) {
        this.stepEvents = stepEvents;
        this.codes = codes;
        this.availability = availability;
        this.access = access;
        this.userRepository = userRepository;
        this.emailRepository = emailRepository;
        this.phoneRepository = phoneRepository;
        this.userMapper = userMapper;
        this.userFieldService = userFieldService;
        this.verificationService = verificationService;
        this.audit = audit;
    }

    @Transactional
    public OrganisationUserResponse addEmail(String platformSlug, Long organisationId, Long userId,
                                             OrgActor requester, AddUserEmailRequest request) {
        Organisation organisation = access.forUser(platformSlug, organisationId, userId, requester);
        OrganisationUser user = access.user(organisation, userId);
        String email = OrgUserInput.email(request.email());
        if (email == null) {
            throw new BadRequestException("Email is required");
        }
        emailRepository.findByOrganisationIdAndEmailIgnoreCase(organisation.getId(), email)
                .ifPresent(existing -> {
                    if (existing.getUser() != null && !existing.getUser().getId().equals(user.getId())) {
                        throw new ConflictException("Email is already registered in this organisation");
                    }
                });
        boolean isPrimary = Boolean.TRUE.equals(request.isPrimary()) || user.getEmails().isEmpty();
        if (isPrimary) {
            user.getEmails().forEach(e -> e.setPrimary(false));
        }
        user.addEmail(email, isPrimary, null);
        user.bumpDataHash();
        OrganisationUser saved = userRepository.save(user);
        audit.logPersisted(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.ORG_USER_UPDATED,
                OrgUserInput.auditName(saved), organisation.getSlug(), organisation.getId(), "added email " + email);
        return userMapper.toResponse(saved, userFieldService.readMetadata(saved.getId()));
    }
    @Transactional
    public OrganisationUserResponse deleteEmail(String platformSlug, Long organisationId, Long userId,
                                                Long emailId, OrgActor requester) {
        Organisation organisation = access.forUser(platformSlug, organisationId, userId, requester);
        OrganisationUser user = access.user(organisation, userId);
        OrganisationUserEmail target = emailOf(user, emailId);
        if (organisation.isEmailRequired() && user.getEmails().size() <= 1) {
            throw new BadRequestException("Cannot remove the only email address when organisation requires email");
        }
        boolean wasPrimary = target.isPrimary();
        user.removeEmail(target.getEmail());
        if (wasPrimary && !user.getEmails().isEmpty()) {
            user.getEmails().stream().findFirst().ifPresent(e -> e.setPrimary(true));
        }
        user.bumpDataHash();
        OrganisationUser saved = userRepository.save(user);
        audit.logPersisted(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.ORG_USER_UPDATED,
                OrgUserInput.auditName(saved), organisation.getSlug(), organisation.getId(), "removed email " + target.getEmail());
        return userMapper.toResponse(saved, userFieldService.readMetadata(saved.getId()));
    }
    @Transactional
    public OrganisationUserResponse setPrimaryEmail(String platformSlug, Long organisationId, Long userId,
                                                    Long emailId, OrgActor requester) {
        Organisation organisation = access.forUser(platformSlug, organisationId, userId, requester);
        OrganisationUser user = access.user(organisation, userId);
        OrganisationUserEmail target = emailOf(user, emailId);
        user.getEmails().forEach(e -> e.setPrimary(false));
        target.setPrimary(true);
        user.bumpDataHash();
        OrganisationUser saved = userRepository.save(user);
        audit.logPersisted(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.ORG_USER_UPDATED,
                OrgUserInput.auditName(saved), organisation.getSlug(), organisation.getId(), "set primary email " + target.getEmail());
        return userMapper.toResponse(saved, userFieldService.readMetadata(saved.getId()));
    }
    @Transactional
    public OrganisationUserResponse addPhone(String platformSlug, Long organisationId, Long userId,
                                             OrgActor requester, AddUserPhoneRequest request) {
        Organisation organisation = access.forUser(platformSlug, organisationId, userId, requester);
        OrganisationUser user = access.user(organisation, userId);
        String phone = OrgUserInput.phone(request.phone());
        if (phone == null) {
            throw new BadRequestException("Phone is required");
        }
        phoneRepository.findByOrganisationIdAndPhone(organisation.getId(), phone)
                .ifPresent(existing -> {
                    if (existing.getUser() != null && !existing.getUser().getId().equals(user.getId())) {
                        throw new ConflictException("Phone number is already registered in this organisation");
                    }
                });
        boolean isPrimary = Boolean.TRUE.equals(request.isPrimary()) || user.getPhones().isEmpty();
        if (isPrimary) {
            user.getPhones().forEach(p -> p.setPrimary(false));
        }
        user.addPhone(phone, isPrimary, null);
        user.bumpDataHash();
        OrganisationUser saved = userRepository.save(user);
        audit.logPersisted(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.ORG_USER_UPDATED,
                OrgUserInput.auditName(saved), organisation.getSlug(), organisation.getId(), "added phone " + phone);
        return userMapper.toResponse(saved, userFieldService.readMetadata(saved.getId()));
    }
    @Transactional
    public OrganisationUserResponse deletePhone(String platformSlug, Long organisationId, Long userId,
                                                Long phoneId, OrgActor requester) {
        Organisation organisation = access.forUser(platformSlug, organisationId, userId, requester);
        OrganisationUser user = access.user(organisation, userId);
        OrganisationUserPhone target = phoneOf(user, phoneId);
        if (organisation.isPhoneRequired() && user.getPhones().size() <= 1) {
            throw new BadRequestException("Cannot remove the only phone number when organisation requires phone");
        }
        boolean wasPrimary = target.isPrimary();
        user.removePhone(target.getPhone());
        if (wasPrimary && !user.getPhones().isEmpty()) {
            user.getPhones().stream().findFirst().ifPresent(p -> p.setPrimary(true));
        }
        user.bumpDataHash();
        OrganisationUser saved = userRepository.save(user);
        audit.logPersisted(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.ORG_USER_UPDATED,
                OrgUserInput.auditName(saved), organisation.getSlug(), organisation.getId(), "removed phone " + target.getPhone());
        return userMapper.toResponse(saved, userFieldService.readMetadata(saved.getId()));
    }
    @Transactional
    public OrganisationUserResponse setPrimaryPhone(String platformSlug, Long organisationId, Long userId,
                                                    Long phoneId, OrgActor requester) {
        Organisation organisation = access.forUser(platformSlug, organisationId, userId, requester);
        OrganisationUser user = access.user(organisation, userId);
        OrganisationUserPhone target = phoneOf(user, phoneId);
        user.getPhones().forEach(p -> p.setPrimary(false));
        target.setPrimary(true);
        user.bumpDataHash();
        OrganisationUser saved = userRepository.save(user);
        audit.logPersisted(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.ORG_USER_UPDATED,
                OrgUserInput.auditName(saved), organisation.getSlug(), organisation.getId(), "set primary phone " + target.getPhone());
        return userMapper.toResponse(saved, userFieldService.readMetadata(saved.getId()));
    }
    /**
     * Sends a verification code/link to one of the user's own addresses so they
     * can prove they own it. Resolves the target from {@code emailId} /
     * {@code phoneId}, falling back to the primary address for the channel; an
     * id that is not on this user is a 404 rather than a silent fallback.
     */
    @Transactional
    public VerificationRequestResponse sendVerification(String platformSlug, Long organisationId, Long userId,
                                                        OrgActor requester, SendUserVerificationRequest request) {
        Organisation organisation = access.forUser(platformSlug, organisationId, userId, requester);
        OrganisationUser user = access.user(organisation, userId);
        VerificationChannel channel = request.channel();
        String address = resolveAddress(user, channel, request.emailId(), request.phoneId());
        // The purpose has to follow the channel: an SMS delivery is a phone
        // verification, and the service rejects a purpose/channel mismatch.
        VerificationPurpose purpose = channel == VerificationChannel.SMS
                ? VerificationPurpose.PHONE_VERIFICATION
                : VerificationPurpose.EMAIL_VERIFICATION;
        // The same rules as the console: only what the organisation turned on,
        // on a channel that can send.
        codes.requireFeature(organisation, purpose);
        requireCanSend(organisation, channel);

        VerificationRequestResponse response = verificationService.requestForUser(
                organisation, user, purpose, channel, address, request.delivery());
        audit.logPersisted(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.ORG_USER_VERIFICATION_SENT,
                OrgUserInput.auditName(user), organisation.getSlug(), organisation.getId(),
                channel.name() + " " + address);
        return response;
    }
    /** Refuses a send the organisation could not deliver, before a code is made. */
    private void requireCanSend(Organisation organisation, VerificationChannel channel) {
        NotifyChannel notifyChannel = NotifyChannel.of(channel);
        if (!availability.canSend(organisation, notifyChannel)) {
            throw new BadRequestException("Sending by " + notifyChannel.apiName()
                    + " is not available for this organisation");
        }
    }

    /**
     * Sends a password reset so the user chooses their own password. The
     * organisation must have password resets enabled; the code is bound to this
     * user, so it cannot be completed by whoever intercepted the mail.
     */
    @Transactional
    public VerificationRequestResponse sendPasswordReset(String platformSlug, Long organisationId, Long userId,
                                                        OrgActor requester, SendPasswordResetRequest request) {
        Organisation organisation = access.forUser(platformSlug, organisationId, userId, requester);
        OrganisationUser user = access.user(organisation, userId);
        if (!user.isEnabled()) {
            throw new BadRequestException("Cannot send a password reset to a disabled account");
        }
        VerificationChannel channel = request.emailId() != null || request.phoneId() == null
                ? VerificationChannel.EMAIL
                : VerificationChannel.SMS;
        String address = resolveAddress(user, channel, request.emailId(), request.phoneId());
        codes.requireFeature(organisation, VerificationPurpose.PASSWORD_RESET);
        requireCanSend(organisation, channel);

        VerificationRequestResponse response = verificationService.requestForUser(
                organisation, user, VerificationPurpose.PASSWORD_RESET, channel, address, request.delivery());
        audit.logPersisted(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.ORG_USER_PASSWORD_RESET_SENT,
                OrgUserInput.auditName(user), organisation.getSlug(), organisation.getId(),
                channel.name() + " " + address);
        return response;
    }
    /**
     * Overrides an address's verified state without proof of ownership. Used by
     * support to unblock a user whose delivery failed; it is a SECURITY-level
     * audit event because it lets an administrator vouch for an address the user
     * has not proven.
     */
    @Transactional
    public OrganisationUserResponse setAddressVerified(String platformSlug, Long organisationId, Long userId,
                                                      Long addressId, boolean email, boolean verified,
                                                      OrgActor requester) {
        Organisation organisation = access.forUser(platformSlug, organisationId, userId, requester);
        OrganisationUser user = access.user(organisation, userId);
        String address;
        if (email) {
            OrganisationUserEmail target = emailOf(user, addressId);
            target.setVerifiedAt(verified ? Instant.now() : null);
            address = target.getEmail();
        } else {
            OrganisationUserPhone target = phoneOf(user, addressId);
            target.setVerifiedAt(verified ? Instant.now() : null);
            address = target.getPhone();
        }
        // A forced "verify at next login" is satisfied once the address is proven,
        // so clear it rather than challenging the user for a no-op.
        OrgStepEvents.Snapshot steps = OrgStepEvents.before(user);
        if (verified && email) {
            user.setRequireEmailVerificationAtNextLogin(false);
        } else if (verified) {
            user.setRequirePhoneVerificationAtNextLogin(false);
        }
        stepEvents.after(user, steps);
        user.bumpDataHash();
        OrganisationUser saved = userRepository.save(user);
        audit.logPersisted(verified ? LogLevel.WARN : LogLevel.INFO, LogCategory.SECURITY,
                verified ? AuthAuditService.ORG_USER_ADDRESS_VERIFIED : AuthAuditService.ORG_USER_ADDRESS_UNVERIFIED,
                OrgUserInput.auditName(saved), organisation.getSlug(), organisation.getId(),
                (email ? "email " : "phone ") + address + " manual override");
        return userMapper.toResponse(saved, userFieldService.readMetadata(saved.getId()));
    }

    /**
     * The address to deliver to: the requested one when it belongs to the user,
     * otherwise their primary address for the channel. A supplied id that is not
     * on this user is rejected so a caller cannot think they targeted one address
     * while another receives the code.
     */
    private String resolveAddress(OrganisationUser user, VerificationChannel channel,
                                  Long emailId, Long phoneId) {
        if (emailId != null) {
            return emailOf(user, emailId).getEmail();
        }
        if (phoneId != null) {
            return phoneOf(user, phoneId).getPhone();
        }
        String primary = channel == VerificationChannel.SMS ? user.getPrimaryPhone() : user.getPrimaryEmail();
        if (primary == null || primary.isBlank()) {
            throw new BadRequestException("The user has no " + channel.name().toLowerCase()
                    + " address to send to — add one first");
        }
        return primary;
    }

    private static OrganisationUserEmail emailOf(OrganisationUser user, Long emailId) {
        return user.getEmails().stream()
                .filter(e -> e.getId() != null && e.getId().equals(emailId))
                .findFirst()
                .orElseThrow(() -> ResourceNotFoundException.of("Organisation user email", emailId));
    }

    private static OrganisationUserPhone phoneOf(OrganisationUser user, Long phoneId) {
        return user.getPhones().stream()
                .filter(p -> p.getId() != null && p.getId().equals(phoneId))
                .findFirst()
                .orElseThrow(() -> ResourceNotFoundException.of("Organisation user phone", phoneId));
    }
}
