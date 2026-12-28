package com.nexxserve.nexxauth.service.verification;

import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.organisation.OrganisationAuthConfigService;
import com.nexxserve.nexxauth.service.orgauth.OrganisationRefreshTokenService;
import com.nexxserve.nexxauth.dto.request.PasswordResetConfirmRequest;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.OrganisationVerificationToken;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationPurpose;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.repository.OrganisationUserRepository;
import com.nexxserve.nexxauth.repository.OrganisationVerificationTokenRepository;
import com.nexxserve.nexxauth.security.lockout.AccountLockoutService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Final step of a password reset: the code or link sent by
 * {@code POST /auth/verifications} (purpose PASSWORD_RESET) plus the new
 * password. Revokes every session of the account.
 */
@Service
public class OrgPasswordResetService {

    private final OrgVerificationCodes codes;
    private final OrganisationVerificationTokenRepository tokenRepository;
    private final OrganisationUserRepository userRepository;
    private final OrganisationAuthConfigService authConfigService;
    private final OrganisationRefreshTokenService refreshTokenService;
    private final AccountLockoutService accountLockout;
    private final AuthAuditService audit;

    public OrgPasswordResetService(OrgVerificationCodes codes,
                                   OrganisationVerificationTokenRepository tokenRepository,
                                   OrganisationUserRepository userRepository,
                                   OrganisationAuthConfigService authConfigService,
                                   OrganisationRefreshTokenService refreshTokenService,
                                   AccountLockoutService accountLockout, AuthAuditService audit) {
        this.codes = codes;
        this.tokenRepository = tokenRepository;
        this.userRepository = userRepository;
        this.authConfigService = authConfigService;
        this.refreshTokenService = refreshTokenService;
        this.accountLockout = accountLockout;
        this.audit = audit;
    }

    @Transactional
    public void confirm(String platformSlug, PasswordResetConfirmRequest request, String clientId,
                        String authHeader) {
        Organisation organisation = codes.organisation(platformSlug, request.organisationId(), clientId);
        codes.requireFeature(organisation, VerificationPurpose.PASSWORD_RESET);

        String rawIdentifier = codes.identifierOf(authHeader, organisation, request.identifier(),
                VerificationPurpose.PASSWORD_RESET);
        if (rawIdentifier == null || rawIdentifier.isBlank()) {
            throw new BadRequestException("Identifier is required");
        }
        VerificationChannel channel = request.channel() != null
                ? request.channel() : OrgVerificationCodes.detectChannel(rawIdentifier);
        String identifier = OrgVerificationCodes.normalize(channel, rawIdentifier);

        Instant now = Instant.now();
        OrganisationVerificationToken token = tokenRepository.findActive(
                        organisation.getId(), VerificationPurpose.PASSWORD_RESET, channel, identifier, now)
                .orElseThrow(() -> new BadRequestException("Invalid or expired reset code"));
        codes.requireBinding(organisation, token, codes.bindingOf(authHeader));
        if (!OrgVerificationCodes.matches(request.token(), token)) {
            codes.recordFailure(token, now);
            throw new BadRequestException("Invalid or expired reset code");
        }

        OrganisationUser user = userRepository.findByOrganisationIdAndEmail(organisation.getId(), identifier)
                .or(() -> userRepository.findByOrganisationIdAndPhone(organisation.getId(), identifier))
                .or(() -> userRepository.findByOrganisationIdAndUsername(organisation.getId(), identifier))
                .orElse(null);
        if (user == null || !user.isEnabled()) {
            audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, AuthAuditService.ORG_PASSWORD_RESET_FAILURE,
                    identifier, organisation.getSlug(), organisation.getId(), "no_account");
            throw new BadRequestException("No account found for this identifier");
        }

        token.setConsumedAt(now);
        authConfigService.setPassword(user, request.newPassword());
        // The owner of the address chose this password: it is confirmed, and
        // any sign-in lock on the account is lifted (the owner got back in).
        user.setPasswordUnconfirmed(false);
        refreshTokenService.revokeAllForUser(user.getId());
        accountLockout.clearUserFailures(organisation.getId(), user.getId());
        accountLockout.clearFailures(organisation.getId(), identifier);
        audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.ORG_PASSWORD_RESET,
                identifier, organisation.getSlug(), organisation.getId(), "channel=" + channel.name());
    }
}
