package com.nexxserve.nexxauth.service.verification;

import java.security.GeneralSecurityException;
import javax.crypto.spec.SecretKeySpec;
import javax.crypto.Mac;
import com.nexxserve.nexxauth.security.jwt.TokenKeys;
import com.nexxserve.nexxauth.service.notify.NexxnotifyTemplates;
import com.nexxserve.nexxauth.service.notify.AuthMessages;
import com.nexxserve.nexxauth.service.notify.NexxnotifyClient;
import com.nexxserve.nexxauth.service.notify.NotificationDeliveryService;
import com.nexxserve.nexxauth.service.notify.NotificationSendException;
import com.nexxserve.nexxauth.service.organisation.OrganisationAuthConfigService;
import com.nexxserve.nexxauth.entity.CodeIpBinding;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationAuthConfig;
import com.nexxserve.nexxauth.entity.OrganisationClient;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.OrganisationVerificationToken;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationDelivery;
import com.nexxserve.nexxauth.entity.VerificationPurpose;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.exception.ResourceNotFoundException;
import com.nexxserve.nexxauth.exception.ServiceUnavailableException;
import com.nexxserve.nexxauth.repository.OrganisationClientRepository;
import com.nexxserve.nexxauth.repository.OrganisationRepository;
import com.nexxserve.nexxauth.repository.OrganisationVerificationTokenRepository;
import com.nexxserve.nexxauth.security.jwt.OrgJwtService;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.util.BearerTokens;
import com.nexxserve.nexxauth.util.ClientIps;
import com.nexxserve.nexxauth.util.IpNetworks;
import com.nexxserve.nexxauth.util.Emails;
import com.nexxserve.nexxauth.util.Hashes;
import com.nexxserve.nexxauth.util.Phones;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;

/**
 * The parts every verification flow shares: generating, storing and checking
 * one-time codes and links (only their SHA-256 is stored), delivering them
 * through nexxnotify, and resolving the organisation and address a public
 * request is about.
 */
@Component
public class OrgVerificationCodes {

    private final OrganisationRepository organisationRepository;
    private final OrganisationClientRepository clientRepository;
    private final OrganisationVerificationTokenRepository tokenRepository;
    private final OrganisationAuthConfigService authConfigService;
    private final NexxnotifyClient nexxnotifyClient;
    private final VerificationProperties properties;
    private final VerificationAttemptRecorder attemptRecorder;
    private final OrgJwtService orgJwtService;
    private final NotificationDeliveryService deliveries;
    private final AuthAuditService audit;
    private final NexxnotifyTemplates templates;
    private final SecureRandom random = new SecureRandom();

    /** Names the key codes and links are hashed with (see {@link #hash}). */
    private static final String CODE_HASH_LABEL = "nexxauth/org-verification-code/v1";
    private final byte[] codeHashKey;

    public OrgVerificationCodes(OrganisationRepository organisationRepository,
                                OrganisationClientRepository clientRepository,
                                OrganisationVerificationTokenRepository tokenRepository,
                                OrganisationAuthConfigService authConfigService,
                                NexxnotifyClient nexxnotifyClient, VerificationProperties properties,
                                VerificationAttemptRecorder attemptRecorder, OrgJwtService orgJwtService,
                                NotificationDeliveryService deliveries, AuthAuditService audit,
                                NexxnotifyTemplates templates, TokenKeys tokenKeys) {
        this.codeHashKey = tokenKeys.derivedKey(CODE_HASH_LABEL);
        this.templates = templates;
        this.organisationRepository = organisationRepository;
        this.clientRepository = clientRepository;
        this.tokenRepository = tokenRepository;
        this.authConfigService = authConfigService;
        this.nexxnotifyClient = nexxnotifyClient;
        this.properties = properties;
        this.attemptRecorder = attemptRecorder;
        this.orgJwtService = orgJwtService;
        this.deliveries = deliveries;
        this.audit = audit;
    }

    public VerificationProperties properties() {
        return properties;
    }

    public boolean notifierConfigured() {
        return nexxnotifyClient.isConfigured();
    }

    // --- preconditions -----------------------------------------------------

    /** Delivery needs nexxnotify; when no base URL is configured the features
     * that depend on it are locked and every request is rejected up front
     * rather than failing at send time. */
    public void requireNotifier() {
        if (!nexxnotifyClient.isConfigured()) {
            throw new BadRequestException(
                    "This feature is not available because the verification service is not configured");
        }
    }

    public void requireFeature(Organisation organisation, VerificationPurpose purpose) {
        OrganisationAuthConfig config = authConfigService.configOf(organisation);
        boolean enabled = switch (purpose) {
            case EMAIL_VERIFICATION -> config.isEmailVerificationEnabled()
                    || config.isRequireEmailVerificationOnRegister();
            case PHONE_VERIFICATION -> config.isPhoneVerificationEnabled()
                    || config.isRequirePhoneVerificationOnRegister();
            case PASSWORD_RESET -> config.isPasswordResetEnabled();
            case LOGIN_OTP -> config.isOtpLoginEnabled();
            case TWO_FACTOR -> config.isTwoFactorEnabled();
        };
        if (!enabled) {
            throw new BadRequestException("This feature is not enabled for the organisation");
        }
    }

    // --- request context ---------------------------------------------------

    /** The organisation of a public request: the client's, or the one named by id. */
    public Organisation organisation(String platformSlug, Long organisationId, String clientId) {
        if (clientId != null && !clientId.isBlank()) {
            OrganisationClient client = clientRepository.findByClientKey(clientId.trim())
                    .orElseThrow(() -> ResourceNotFoundException.of("Organisation client", clientId));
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
     * The identifier a confirm request is about: the one in the action token
     * of the Authorization header, if any (it must belong to this organisation,
     * agree with the request's identifier and, when {@code purpose} is given,
     * carry that purpose), otherwise the request's own.
     */
    public String identifierOf(String authHeader, Organisation organisation, String requestIdentifier,
                               VerificationPurpose purpose) {
        String raw = BearerTokens.of(authHeader);
        if (raw == null || raw.isBlank()) {
            return requestIdentifier;
        }
        String identifier = requestIdentifier;
        try {
            Claims claims = orgJwtService.parseActionToken(raw);
            Long tokenOrgId = claims.get(OrgJwtService.CLAIM_ORG_ID, Long.class);
            if (tokenOrgId != null && !tokenOrgId.equals(organisation.getId())) {
                throw new BadRequestException("Action token belongs to another organisation");
            }
            String tokenIdentifier = claims.get(OrgJwtService.CLAIM_IDENTIFIER, String.class);
            if (tokenIdentifier != null && !tokenIdentifier.isBlank()) {
                if (requestIdentifier != null && !requestIdentifier.isBlank()
                        && !requestIdentifier.equalsIgnoreCase(tokenIdentifier)) {
                    throw new BadRequestException("Action token identifier does not match request identifier");
                }
                identifier = tokenIdentifier;
            }
            if (purpose != null) {
                String tokenPurpose = claims.get(OrgJwtService.CLAIM_PURPOSE, String.class);
                if (tokenPurpose != null && !tokenPurpose.isBlank() && !purpose.name().equals(tokenPurpose)) {
                    throw new BadRequestException("Action token purpose does not match " + purpose.name());
                }
            }
        } catch (JwtException e) {
            throw new BadRequestException("Invalid or expired action token: " + e.getMessage());
        }
        return identifier;
    }

    // --- addresses ---------------------------------------------------------

    public static VerificationChannel detectChannel(String rawIdentifier) {
        if (rawIdentifier == null || rawIdentifier.isBlank()) {
            return VerificationChannel.EMAIL;
        }
        String trimmed = rawIdentifier.trim();
        if (trimmed.contains("@")) {
            return VerificationChannel.EMAIL;
        }
        String digits = trimmed.replaceAll("[^0-9]", "");
        if (trimmed.startsWith("+") || (digits.length() >= 7 && digits.length() <= 15
                && trimmed.matches("^[+0-9\\s\\-\\(\\)]{7,25}$"))) {
            return VerificationChannel.SMS;
        }
        return VerificationChannel.EMAIL;
    }

    public static String normalize(VerificationChannel channel, String identifier) {
        String normalized = switch (channel) {
            case EMAIL -> Emails.normalize(identifier);
            case SMS -> Phones.normalize(identifier);
        };
        if (normalized == null || normalized.isBlank()) {
            throw new BadRequestException(
                    "Invalid " + (channel == VerificationChannel.EMAIL ? "email" : "phone number"));
        }
        return normalized;
    }

    /** The normalized primary address of {@code user} on the given channel. */
    public static String addressOf(OrganisationUser user, VerificationChannel channel) {
        return normalize(channel, switch (channel) {
            case EMAIL -> user.getPrimaryEmail();
            case SMS -> user.getPrimaryPhone();
        });
    }

    // --- codes -------------------------------------------------------------

    public String generate(VerificationDelivery delivery) {
        return switch (delivery) {
            case OTP -> generateOtp();
            case LINK -> generateLinkToken();
        };
    }

    public String generateOtp() {
        int length = properties.getOtpLength();
        int value = random.nextInt((int) Math.pow(10, length));
        return String.format("%0" + length + "d", value);
    }

    private String generateLinkToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** Rejects a new code while the last active one is younger than the resend interval. */
    public void enforceResendInterval(Organisation organisation, VerificationPurpose purpose,
                                      VerificationChannel channel, String identifier, Instant now) {
        tokenRepository.findFirstByOrganisationIdAndPurposeAndChannelAndIdentifierAndConsumedAtIsNullOrderByCreatedAtDesc(
                        organisation.getId(), purpose, channel, identifier)
                .ifPresent(active -> {
                    Duration wait = Duration.between(now, active.getCreatedAt().plus(properties.getResendInterval()));
                    if (!wait.isNegative() && !wait.isZero()) {
                        throw new BadRequestException("Please wait before requesting another code");
                    }
                });
    }

    /** Stores the hash of {@code value} as a new verification token. With
     * {@code supersede}, active tokens for the same address and purpose are
     * removed first, so only one is ever valid. */
    public OrganisationVerificationToken store(Organisation organisation, OrganisationUser user,
                                               VerificationPurpose purpose, VerificationChannel channel,
                                               VerificationDelivery delivery, String identifier,
                                               String value, Duration ttl, boolean supersede) {
        Instant now = Instant.now();
        OrganisationVerificationToken token = new OrganisationVerificationToken();
        token.setOrganisation(organisation);
        token.setOrganisationUser(user);
        token.setPurpose(purpose);
        token.setChannel(channel);
        token.setDelivery(delivery);
        token.setIdentifier(identifier);
        token.setTokenHash(hash(value));
        token.setExpiresAt(now.plus(ttl));
        token.setSentAt(now);
        if (supersede) {
            tokenRepository.deleteActiveForIdentifier(organisation.getId(), purpose, channel, identifier);
        }
        return tokenRepository.save(token);
    }

    // --- binding a code to the request that asked for it ----------------------

    /**
     * Binds a code a client asked for to that request: it records the caller's
     * IP and returns a fresh nonce, of which only the hash is stored. The nonce
     * goes into the verification token returned with the code, so the code is
     * only accepted together with that token, from that IP.
     */
    public String bindToRequester(OrganisationVerificationToken token) {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        String nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        token.setBindingHash(Hashes.sha256Base64(nonce));
        token.setRequestIp(currentIp());
        return nonce;
    }

    /** Records the caller's IP on a code sent during its sign-in (the
     * challenge token already ties the code to that sign-in). */
    public void lockToRequesterIp(OrganisationVerificationToken token) {
        token.setRequestIp(currentIp());
    }

    /**
     * The binding nonce of the first of {@code rawTokens} that carries one:
     * each is a verification token, raw or as an Authorization header value.
     * A token that is not a valid action token is refused.
     */
    public String bindingOf(String... rawTokens) {
        for (String value : rawTokens) {
            String raw = BearerTokens.of(value);
            if (raw == null && value != null && !value.isBlank()) {
                raw = value.trim();
            }
            if (raw == null || raw.isBlank()) {
                continue;
            }
            try {
                String binding = orgJwtService.parseActionToken(raw).get(OrgJwtService.CLAIM_BINDING, String.class);
                if (binding != null && !binding.isBlank()) {
                    return binding;
                }
            } catch (JwtException e) {
                throw new BadRequestException("Invalid or expired verification token");
            }
        }
        return null;
    }

    /**
     * Refuses a bound code that arrives without its verification token, or
     * from another IP than the one that asked for it (per
     * the organisation's setting, else {@code app.verification.ip-binding}). An IP mismatch counts as a failed
     * attempt and is logged with both addresses. Codes without a binding
     * (admin sends, sign-up sends, links) pass.
     */
    public void requireBinding(Organisation organisation, OrganisationVerificationToken token, String binding) {
        if (token.getBindingHash() != null && binding == null
                && properties.getCodeToken() == VerificationProperties.CodeToken.LOG_ONLY) {
            // Switch-over while client apps learn to send the token: let it
            // through, and say which app still needs updating.
            audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, AuthAuditService.ORG_CODE_TOKEN_MISSING,
                    token.getIdentifier(), organisation.getSlug(), organisation.getId(),
                    token.getPurpose().name() + " client=" + currentClientId());
        } else if (token.getBindingHash() != null && (binding == null || !MessageDigest.isEqual(
                Hashes.sha256Base64(binding).getBytes(StandardCharsets.UTF_8),
                token.getBindingHash().getBytes(StandardCharsets.UTF_8)))) {
            throw new BadRequestException(
                    "Send this code with the verification token returned when it was requested");
        }
        String requestedFrom = token.getRequestIp();
        if (requestedFrom == null) {
            return;
        }
        CodeIpBinding mode = authConfigService.effectiveCodeIpBinding(authConfigService.configOf(organisation));
        if (mode == CodeIpBinding.OFF) {
            return;
        }
        String usedFrom = currentIp();
        boolean same = mode == CodeIpBinding.NETWORK
                ? IpNetworks.sameNetwork(requestedFrom, usedFrom)
                : IpNetworks.sameAddress(requestedFrom, usedFrom);
        if (!same) {
            recordFailure(token, Instant.now());
            audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, AuthAuditService.ORG_CODE_IP_MISMATCH,
                    token.getIdentifier(), organisation.getSlug(), organisation.getId(),
                    token.getPurpose().name() + " requested_from=" + requestedFrom + " used_from=" + usedFrom);
            throw new BadRequestException(
                    "This code must be entered from the network that requested it: request a new code");
        }
    }

    private static String currentClientId() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                ? attributes.getRequest().getHeader("X-Client-Id") : null;
    }

    private static String currentIp() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                ? ClientIps.resolve(attributes.getRequest()) : null;
    }

    /** Constant-time comparison of a submitted code with a stored token. */
    public boolean matches(String code, OrganisationVerificationToken token) {
        return MessageDigest.isEqual(hash(code).getBytes(StandardCharsets.UTF_8),
                token.getTokenHash().getBytes(StandardCharsets.UTF_8));
    }

    /**
     * How a code or link value is stored: HMAC-SHA256 with a key derived from
     * the JWT secret. A plain hash of a 6-digit code is reversed by trying
     * the million values, so a copy of the database would reveal every
     * active code; without the key it reveals none.
     */
    public String hash(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(codeHashKey, "HmacSHA256"));
            return Base64.getEncoder().encodeToString(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is unavailable", e);
        }
    }

    /** Counts a failed attempt in its own transaction so it survives the
     * rollback caused by the exception every caller throws next. */
    public void recordFailure(OrganisationVerificationToken token, Instant now) {
        attemptRecorder.recordFailure(token, now);
    }

    /**
     * Sends {@code value} to {@code identifier} and records the outcome, sent
     * or failed, so the tenant can see what happened to it.
     *
     * @throws ServiceUnavailableException when it could not be sent
     */
    public void deliver(Organisation organisation, VerificationPurpose purpose, VerificationDelivery delivery,
                        VerificationChannel channel, String identifier, String value) {
        deliver(organisation, AuthMessages.Kind.of(purpose), purpose, delivery, channel, identifier, value);
    }

    /** As above, worded for {@code kind} (a deletion code is stored as a sign-in code but says what it is). */
    public void deliver(Organisation organisation, AuthMessages.Kind kind, VerificationPurpose purpose,
                        VerificationDelivery delivery, VerificationChannel channel, String identifier, String value) {
        String link = delivery == VerificationDelivery.LINK
                ? properties.getBaseUrl() + "/" + organisation.getPlatform().getSlug()
                        + "/auth/verifications/complete?token=" + value
                : null;
        Map<String, Object> variables = AuthMessages.variables(organisation, kind,
                link == null ? value : null, link, properties.ttlFor(delivery));
        templates.upgradeOldDefaults(organisation);
        NotificationDeliveryService.Send send = new NotificationDeliveryService.Send(
                organisation, purpose, channel, delivery, identifier);
        try {
            deliveries.recordSent(send,
                    nexxnotifyClient.sendForOrganisation(organisation, delivery, channel, identifier, variables));
        } catch (NotificationSendException e) {
            deliveries.recordFailed(send, e.code());
            throw new ServiceUnavailableException(e.getMessage());
        }
    }
}
