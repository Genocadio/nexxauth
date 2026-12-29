package com.nexxserve.nexxauth.service.orgauth;

import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.webhook.WebhookOutbox;
import com.nexxserve.nexxauth.service.verification.OrgVerificationCodes;
import com.nexxserve.nexxauth.service.orguser.OrgUserInput;
import com.nexxserve.nexxauth.service.verification.VerificationAttemptRecorder;
import com.nexxserve.nexxauth.dto.request.OrgDeleteAccountRequest;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationClient;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.OrganisationVerificationToken;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationPurpose;
import com.nexxserve.nexxauth.exception.AccountDeletedException;
import com.nexxserve.nexxauth.exception.InvalidCredentialsException;
import com.nexxserve.nexxauth.repository.OrganisationUserRepository;
import com.nexxserve.nexxauth.repository.OrganisationVerificationTokenRepository;
import com.nexxserve.nexxauth.security.lockout.AccountLockoutService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

/**
 * Self-service account deletion with credentials
 * ({@code POST /{slug}/auth/delete-account}): the identifier plus the password
 * or a sign-in code. The account is soft-deleted and every session revoked.
 */
@Service
public class OrgAccountDeletionService {

    private final OrgAuthGate gate;
    private final OrgUserLookup userLookup;
    private final OrganisationUserRepository userRepository;
    private final OrganisationVerificationTokenRepository tokenRepository;
    private final VerificationAttemptRecorder attemptRecorder;
    private final OrganisationRefreshTokenService refreshTokenService;
    private final PasswordEncoder passwordEncoder;
    private final AccountLockoutService accountLockout;
    private final WebhookOutbox authWebhookEmitter;
    private final AuthAuditService audit;
    private final OrgVerificationCodes codes;

    public OrgAccountDeletionService(OrgAuthGate gate, OrgUserLookup userLookup,
                                     OrganisationUserRepository userRepository,
                                     OrganisationVerificationTokenRepository tokenRepository,
                                     VerificationAttemptRecorder attemptRecorder,
                                     OrganisationRefreshTokenService refreshTokenService,
                                     PasswordEncoder passwordEncoder, AccountLockoutService accountLockout,
                                     WebhookOutbox authWebhookEmitter, AuthAuditService audit,
                                     OrgVerificationCodes codes) {
        this.codes = codes;
        this.gate = gate;
        this.userLookup = userLookup;
        this.userRepository = userRepository;
        this.tokenRepository = tokenRepository;
        this.attemptRecorder = attemptRecorder;
        this.refreshTokenService = refreshTokenService;
        this.passwordEncoder = passwordEncoder;
        this.accountLockout = accountLockout;
        this.authWebhookEmitter = authWebhookEmitter;
        this.audit = audit;
    }

    @Transactional
    public void deleteAccount(String platformSlug, OrgDeleteAccountRequest request, String clientId) {
        OrganisationClient client = gate.client(clientId);
        gate.requireAllowed(client, OrgAuthGate.Action.DELETE_ACCOUNT);
        Organisation organisation = gate.organisation(platformSlug, client, request.organisationId());

        String identifier = request.identifier().trim();
        OrganisationUser user = userLookup.bySignInIdentifierOrField(organisation, identifier, request.identifierType())
                .orElseThrow(() -> {
                    audit.orgLoginFailure(organisation, identifier, "delete_account_user_not_found");
                    return new InvalidCredentialsException();
                });
        if (user.isDeleted()) {
            throw new AccountDeletedException("This account has already been deleted");
        }
        if (!proves(organisation, user, identifier, request)) {
            accountLockout.recordFailure(organisation.getId(), identifier);
            audit.orgLoginFailure(organisation, identifier, "delete_account_invalid_credentials");
            throw new InvalidCredentialsException();
        }

        user.markDeleted();
        userRepository.save(user);
        refreshTokenService.revokeAllForUser(user.getId());
        authWebhookEmitter.userSessionRevoked(user, "USER_DELETED");
        audit.logPersisted(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.ORG_USER_DELETED,
                OrgUserInput.auditName(user), organisation.getSlug(), organisation.getId(), "direct_credentials_delete");
    }

    /** True when the request carries the user's password or a valid sign-in
     * code for the identifier (which is then used up). */
    private boolean proves(Organisation organisation, OrganisationUser user, String identifier,
                           OrgDeleteAccountRequest request) {
        if (request.password() != null && !request.password().isBlank()) {
            String hash = user.getPasswordHash();
            return hash != null && passwordEncoder.matches(request.password(), hash);
        }
        String code = request.resolvedVerificationCode();
        if (code == null) {
            return false;
        }
        VerificationChannel channel = OrgUserLookup.channelOf(request.identifierType(), identifier);
        Instant now = Instant.now();
        Optional<OrganisationVerificationToken> token = tokenRepository.findActive(organisation.getId(),
                VerificationPurpose.LOGIN_OTP, channel, OrgUserLookup.normalize(channel, identifier), now);
        if (token.isEmpty()) {
            return false;
        }
        boolean matches = codes.matches(code, token.get());
        if (matches) {
            token.get().setConsumedAt(now);
        } else {
            // Counted in its own transaction, so max-attempts applies here too.
            attemptRecorder.recordFailure(token.get(), now);
        }
        return matches;
    }
}
