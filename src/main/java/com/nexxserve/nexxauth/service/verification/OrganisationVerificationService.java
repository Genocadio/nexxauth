package com.nexxserve.nexxauth.service.verification;

import com.nexxserve.nexxauth.service.notify.AuthMessages;
import com.nexxserve.nexxauth.service.orgauth.OrgStepEvents;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.organisation.OrganisationAuthConfigService;
import com.nexxserve.nexxauth.dto.request.VerificationRequest;
import com.nexxserve.nexxauth.dto.request.VerificationVerifyRequest;
import com.nexxserve.nexxauth.dto.response.VerificationRequestResponse;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.OrgIdentifierType;
import com.nexxserve.nexxauth.entity.OrgUserAction;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationAuthConfig;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.OrganisationVerificationToken;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationDelivery;
import com.nexxserve.nexxauth.entity.VerificationPurpose;
import com.nexxserve.nexxauth.exception.AccountDeletedException;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.exception.InvalidCredentialsException;
import com.nexxserve.nexxauth.repository.OrganisationUserRepository;
import com.nexxserve.nexxauth.repository.OrganisationVerificationTokenRepository;
import com.nexxserve.nexxauth.security.jwt.OrgJwtService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Org-level verification via nexxnotify: sending numeric codes and magic links
 * to an email address or phone number, and confirming address ownership with
 * them. Each feature (email verification, phone verification, password reset,
 * code sign-in) is toggled per organisation in {@link OrganisationAuthConfig}.
 * <p>
 * Only the SHA-256 of a code or link is stored. Values are single-use,
 * time-boxed, throttled per address and invalidated after
 * {@code app.verification.max-attempts} failures. Login challenges live in
 * {@link OrgLoginChallengeService}, the reset step in {@link OrgPasswordResetService}.
 */
@Service
public class OrganisationVerificationService {

    private static final Logger log = LoggerFactory.getLogger(OrganisationVerificationService.class);

    private final OrgVerificationCodes codes;
    private final OrganisationUserRepository userRepository;
    private final OrganisationVerificationTokenRepository tokenRepository;
    private final OrganisationAuthConfigService authConfigService;
    private final OrgJwtService orgJwtService;
    private final AuthAuditService audit;

    private final OrgStepEvents stepEvents;

    public OrganisationVerificationService(OrgVerificationCodes codes,
                                           OrganisationUserRepository userRepository,
                                           OrganisationVerificationTokenRepository tokenRepository,
                                           OrganisationAuthConfigService authConfigService,
                                           OrgJwtService orgJwtService, AuthAuditService audit, OrgStepEvents stepEvents) {
        this.stepEvents = stepEvents;
        this.codes = codes;
        this.userRepository = userRepository;
        this.tokenRepository = tokenRepository;
        this.authConfigService = authConfigService;
        this.orgJwtService = orgJwtService;
        this.audit = audit;
    }

    // ---------------------------------------------------------------------
    // Request a code / link
    // ---------------------------------------------------------------------

    @Transactional
    public VerificationRequestResponse request(String platformSlug, VerificationRequest request,
                                               String clientId) {
        Organisation organisation = codes.organisation(platformSlug, request.organisationId(), clientId);
        VerificationPurpose purpose = request.purpose() != null ? request.purpose() : VerificationPurpose.LOGIN_OTP;
        codes.requireFeature(organisation, purpose);
        codes.requireNotifier();

        VerificationChannel channel = request.channel() != null ? request.channel()
                : request.identifierType() == OrgIdentifierType.PHONE ? VerificationChannel.SMS
                : request.identifierType() == OrgIdentifierType.EMAIL ? VerificationChannel.EMAIL
                : OrgVerificationCodes.detectChannel(request.identifier());
        validatePurposeVsChannel(purpose, channel);
        if (purpose == VerificationPurpose.LOGIN_OTP
                && !(channel == VerificationChannel.EMAIL ? organisation.isEmailCanLogin() : organisation.isPhoneCanLogin())) {
            // Matches the check at sign-in: no point sending a code that can
            // never be used, and it keeps a disabled channel from being a way in.
            throw new BadRequestException("Sign-in by " + (channel == VerificationChannel.EMAIL ? "email" : "phone")
                    + " is not enabled for this organisation");
        }
        VerificationDelivery delivery = effectiveDelivery(organisation, purpose, request.delivery());

        String identifier = OrgVerificationCodes.normalize(channel, request.identifier());
        OrganisationUser user = findUser(organisation, identifier, purpose);
        if (user != null && user.isDeleted()
                && (purpose == VerificationPurpose.LOGIN_OTP || purpose == VerificationPurpose.TWO_FACTOR)) {
            throw new AccountDeletedException("This account has been deleted");
        }
        // Asked for by a client on the user's behalf: bound to this request.
        return issue(organisation, user, purpose, channel, delivery, identifier, request.identifierType(), true);
    }

    /**
     * Admin-triggered send for a known user and a specific address they own.
     *
     * <p>Unlike {@link #request}, the caller already resolved the user, so the
     * code is always bound to them (the public path deliberately leaves the
     * token owner null for LOGIN_OTP to avoid confirming who holds an address).
     * The address must already be one of the user's own, which the caller is
     * responsible for checking — this method sends to whatever it is handed.
     */
    @Transactional
    public VerificationRequestResponse requestForUser(Organisation organisation, OrganisationUser user,
                                                      VerificationPurpose purpose, VerificationChannel channel,
                                                      String address, VerificationDelivery delivery) {
        codes.requireFeature(organisation, purpose);
        codes.requireNotifier();
        validatePurposeVsChannel(purpose, channel);
        // Sent by an admin: the user enters it on their own device, so it is not bound.
        return issue(organisation, user, purpose, channel, effectiveDelivery(organisation, purpose, delivery),
                OrgVerificationCodes.normalize(channel, address), null, false);
    }

    /**
     * Sends a one-time code to one of the user's own addresses as re-authentication
     * for self-service account deletion. Deliberately not gated by the org's
     * OTP-login toggle: deleting an account must be possible even for password-only
     * organisations, provided a notification channel is configured.
     */
    @Transactional
    public VerificationRequestResponse requestDeletionCode(Organisation organisation, OrganisationUser user,
                                                           VerificationChannel channel) {
        codes.requireNotifier();
        VerificationChannel effective = channel != null ? channel : VerificationChannel.EMAIL;
        if (effective == VerificationChannel.EMAIL && isBlank(user.getPrimaryEmail())) {
            throw new BadRequestException("This account has no email address to send a deletion code to");
        }
        if (effective == VerificationChannel.SMS && isBlank(user.getPrimaryPhone())) {
            throw new BadRequestException("This account has no phone number to send a deletion code to");
        }
        return issue(organisation, user, VerificationPurpose.LOGIN_OTP, AuthMessages.Kind.DELETE_ACCOUNT, effective,
                VerificationDelivery.OTP, OrgVerificationCodes.addressOf(user, effective), null, false);
    }

    /**
     * Checks a code issued by {@link #requestDeletionCode} and consumes it on
     * success. Uses the same purpose/channel/identifier lookup as OTP login so
     * a code issued for sign-in also proves ownership here.
     */
    @Transactional
    public void verifyDeletionCode(Organisation organisation, OrganisationUser user,
                                   VerificationChannel channel, String code) {
        VerificationChannel effective = channel != null ? channel : VerificationChannel.EMAIL;
        String identifier = OrgVerificationCodes.addressOf(user, effective);
        Instant now = Instant.now();
        OrganisationVerificationToken token = tokenRepository.findActive(organisation.getId(),
                        VerificationPurpose.LOGIN_OTP, effective, identifier, now)
                .orElseThrow(InvalidCredentialsException::new);
        if (!codes.matches(code.trim(), token)) {
            codes.recordFailure(token, now);
            throw new InvalidCredentialsException();
        }
        token.setConsumedAt(now);
        tokenRepository.save(token);
    }

    // ---------------------------------------------------------------------
    // Confirm an address (email / phone verification)
    // ---------------------------------------------------------------------

    /** Confirms a numeric code for {@code EMAIL_VERIFICATION} or
     * {@code PHONE_VERIFICATION}: the address is stamped verified on the
     * owning user, who is returned. */
    @Transactional
    public OrganisationUser verifyOtp(String platformSlug, VerificationVerifyRequest request, String clientId,
                                      String authHeader) {
        VerificationPurpose purpose = request.purpose();
        if (purpose != VerificationPurpose.EMAIL_VERIFICATION
                && purpose != VerificationPurpose.PHONE_VERIFICATION) {
            throw new BadRequestException("This endpoint only confirms address verification codes");
        }
        Organisation organisation = codes.organisation(platformSlug, request.organisationId(), clientId);
        codes.requireFeature(organisation, purpose);

        String rawIdentifier = codes.identifierOf(authHeader, organisation, request.identifier(), null);
        if (rawIdentifier == null || rawIdentifier.isBlank()) {
            throw new BadRequestException("Identifier is required");
        }
        VerificationChannel channel = purpose == VerificationPurpose.EMAIL_VERIFICATION
                ? VerificationChannel.EMAIL : VerificationChannel.SMS;
        String identifier = OrgVerificationCodes.normalize(channel, rawIdentifier);
        OrganisationUser user = findUser(organisation, identifier, purpose);
        if (user == null) {
            // Same answer as a wrong code: this endpoint must not tell whether
            // an address belongs to an account.
            throw new BadRequestException("Invalid or expired code");
        }

        Instant now = Instant.now();
        OrganisationVerificationToken token = tokenRepository.findActive(
                        organisation.getId(), purpose, channel, identifier, now)
                .orElseThrow(() -> new BadRequestException("Invalid or expired code"));
        // The verification token comes in the body when the Authorization
        // header carries the sign-in token (gated or challenge) instead.
        codes.requireBinding(organisation, token, codes.bindingOf(request.verificationToken(), authHeader));
        if (!codes.matches(request.code(), token)) {
            codes.recordFailure(token, now);
            throw new BadRequestException("Invalid or expired code");
        }

        token.setConsumedAt(now);
        markVerified(user, purpose, identifier, now);
        audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.ORG_IDENTIFIER_VERIFIED,
                identifier, organisation.getSlug(), organisation.getId(), purpose.name() + " " + channel.name());
        return user;
    }

    /** Confirms a magic link for {@code EMAIL_VERIFICATION} / {@code PHONE_VERIFICATION}. */
    @Transactional
    public void completeViaLink(String platformSlug, String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new BadRequestException("Token is required");
        }
        Instant now = Instant.now();
        OrganisationVerificationToken token = tokenRepository
                .findFirstByTokenHashAndConsumedAtIsNull(codes.hash(rawToken))
                .orElseThrow(() -> new BadRequestException("Invalid or expired link"));
        if (token.isExpired(now)) {
            throw new BadRequestException("Invalid or expired link");
        }
        VerificationPurpose purpose = token.getPurpose();
        if (purpose != VerificationPurpose.EMAIL_VERIFICATION
                && purpose != VerificationPurpose.PHONE_VERIFICATION) {
            throw new BadRequestException("This link is not for address verification");
        }
        // The link may be opened from any client: only the platform slug must match.
        if (!token.getOrganisation().isOnPlatform(platformSlug)) {
            throw new BadRequestException("Invalid or expired link");
        }
        OrganisationUser user = token.getOrganisationUser();
        if (user == null || !user.getOrganisation().getId().equals(token.getOrganisation().getId())) {
            throw new BadRequestException("Invalid or expired link");
        }
        token.setConsumedAt(now);
        markVerified(user, purpose, token.getIdentifier(), now);
        audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.ORG_IDENTIFIER_VERIFIED,
                token.getIdentifier(), token.getOrganisation().getSlug(),
                token.getOrganisation().getId(), purpose.name() + " via link");
    }

    // ---------------------------------------------------------------------
    // Verification required at registration
    // ---------------------------------------------------------------------

    /** When the organisation requires email/phone verification at registration,
     * a code or link (the org's verification mode) is sent immediately for each
     * unverified address so the gated session can be unlocked right away. */
    @Transactional
    public void sendOnRegisterVerification(Organisation organisation, OrganisationUser user) {
        OrganisationAuthConfig config = authConfigService.configOf(organisation);
        boolean sendEmail = config.isRequireEmailVerificationOnRegister()
                && !isBlank(user.getPrimaryEmail()) && !user.isEmailVerified();
        boolean sendPhone = config.isRequirePhoneVerificationOnRegister()
                && !isBlank(user.getPrimaryPhone()) && !user.isPhoneVerified();
        if (!sendEmail && !sendPhone) {
            return;
        }
        if (!codes.notifierConfigured()) {
            // Without a notification service there is nothing to send: skip so
            // registration still succeeds; the account stays unverified and the
            // verification features remain locked.
            log.warn("Skipping register verification for org {}: notification service is not configured",
                    organisation.getSlug());
            return;
        }
        VerificationDelivery mode = config.getVerificationMode();
        if (sendEmail) {
            sendRegisterVerification(organisation, user, VerificationPurpose.EMAIL_VERIFICATION,
                    VerificationChannel.EMAIL, mode);
        }
        if (sendPhone) {
            sendRegisterVerification(organisation, user, VerificationPurpose.PHONE_VERIFICATION,
                    VerificationChannel.SMS, mode);
        }
    }

    private void sendRegisterVerification(Organisation organisation, OrganisationUser user,
                                          VerificationPurpose purpose, VerificationChannel channel,
                                          VerificationDelivery delivery) {
        String identifier = OrgVerificationCodes.addressOf(user, channel);
        String value = codes.generate(delivery);
        codes.store(organisation, user, purpose, channel, delivery, identifier, value,
                codes.properties().ttlFor(delivery), false);
        codes.deliver(organisation, purpose, delivery, channel, identifier, value);
        audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.ORG_VERIFICATION_SENT,
                identifier, organisation.getSlug(), organisation.getId(),
                "register-required " + purpose.name() + " " + channel.name());
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    /**
     * Creates, stores and delivers one verification for {@code identifier},
     * superseding any active token for the same (org, purpose, channel,
     * address). The action token returned tells the client what the address
     * must do next (enter a code, follow a link).
     */
    private VerificationRequestResponse issue(Organisation organisation, OrganisationUser user,
                                              VerificationPurpose purpose, VerificationChannel channel,
                                              VerificationDelivery delivery, String identifier,
                                              OrgIdentifierType identifierType, boolean bindToRequester) {
        return issue(organisation, user, purpose, AuthMessages.Kind.of(purpose), channel, delivery, identifier,
                identifierType, bindToRequester);
    }

    private VerificationRequestResponse issue(Organisation organisation, OrganisationUser user,
                                              VerificationPurpose purpose, AuthMessages.Kind kind,
                                              VerificationChannel channel,
                                              VerificationDelivery delivery, String identifier,
                                              OrgIdentifierType identifierType, boolean bindToRequester) {
        codes.enforceResendInterval(organisation, purpose, channel, identifier, Instant.now());
        String value = codes.generate(delivery);
        Duration ttl = codes.properties().ttlFor(delivery);
        var stored = codes.store(organisation, user, purpose, channel, delivery, identifier, value, ttl, true);
        // A link is opened from the message, often on another device: only
        // typed codes are bound to the request and its token.
        String binding = bindToRequester && delivery == VerificationDelivery.OTP ? codes.bindToRequester(stored) : null;

        // No account holds this address: everything above still happens (a
        // stored code, the resend interval, the same response), so the caller
        // cannot tell, but nothing is sent. A code nobody can use would only
        // spam the address and, by SMS, cost money.
        if (user != null) {
            codes.deliver(organisation, kind, purpose, delivery, channel, identifier, value);
        }
        audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.ORG_VERIFICATION_SENT,
                identifier, organisation.getSlug(), organisation.getId(),
                purpose.name() + " " + channel.name() + " " + delivery.name() + (user == null ? " no_account" : ""));

        List<OrgUserAction> actions = purpose == VerificationPurpose.PASSWORD_RESET
                ? List.of(OrgUserAction.CHANGE_PASSWORD)
                : List.of(OrgUserAction.OTP_NEEDED);
        // Never put the user id in this token: it is returned to whoever asked
        // for the code, so it must not reveal or stand for the account.
        String actionToken = orgJwtService.generateVerificationToken(
                organisation, identifier, identifierType, actions, purpose.name(), ttl, binding);
        return new VerificationRequestResponse(purpose, channel, delivery, identifier,
                ttl.toSeconds(), actionToken, "Bearer");
    }

    /** The requested delivery, else the organisation's verification mode. A
     * sign-in code is only ever a code typed back into the login form. */
    private VerificationDelivery effectiveDelivery(Organisation organisation, VerificationPurpose purpose,
                                                   VerificationDelivery requested) {
        VerificationDelivery delivery = requested != null
                ? requested : authConfigService.configOf(organisation).getVerificationMode();
        if (delivery == null || (purpose == VerificationPurpose.LOGIN_OTP && delivery != VerificationDelivery.OTP)) {
            return VerificationDelivery.OTP;
        }
        return delivery;
    }

    private static void validatePurposeVsChannel(VerificationPurpose purpose, VerificationChannel channel) {
        boolean mismatch = switch (purpose) {
            case EMAIL_VERIFICATION -> channel != VerificationChannel.EMAIL;
            case PHONE_VERIFICATION -> channel != VerificationChannel.SMS;
            default -> false;
        };
        if (mismatch) {
            throw new BadRequestException("The channel does not match the verification purpose");
        }
    }

    /** The user owning {@code identifier}, or {@code null}. Callers answer an
     * unknown address exactly like a known one (anti-enumeration). */
    private OrganisationUser findUser(Organisation organisation, String identifier, VerificationPurpose purpose) {
        Long orgId = organisation.getId();
        return switch (purpose) {
            case EMAIL_VERIFICATION -> userRepository.findByOrganisationIdAndEmail(orgId, identifier).orElse(null);
            case PHONE_VERIFICATION -> userRepository.findByOrganisationIdAndPhone(orgId, identifier).orElse(null);
            default -> userRepository.findByOrganisationIdAndEmail(orgId, identifier)
                    .or(() -> userRepository.findByOrganisationIdAndPhone(orgId, identifier))
                    .or(() -> userRepository.findByOrganisationIdAndUsername(orgId, identifier))
                    .orElse(null);
        };
    }

    private void markVerified(OrganisationUser user, VerificationPurpose purpose, String identifier, Instant now) {
        OrgStepEvents.Snapshot steps = OrgStepEvents.before(user);
        if (purpose == VerificationPurpose.EMAIL_VERIFICATION) {
            user.getEmails().stream()
                    .filter(e -> e.getEmail().equalsIgnoreCase(identifier))
                    .findFirst()
                    .ifPresentOrElse(e -> e.setVerifiedAt(now), () -> user.addEmail(identifier, true, now));
            if (user.isEmailVerified()) {
                user.setRequireEmailVerificationAtNextLogin(false);
            }
        } else if (purpose == VerificationPurpose.PHONE_VERIFICATION) {
            user.getPhones().stream()
                    .filter(p -> p.getPhone().equals(identifier))
                    .findFirst()
                    .ifPresentOrElse(p -> p.setVerifiedAt(now), () -> user.addPhone(identifier, true, now));
            if (user.isPhoneVerified()) {
                user.setRequirePhoneVerificationAtNextLogin(false);
            }
        }
        stepEvents.after(user, steps);
        user.bumpDataHash();
        userRepository.save(user);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
