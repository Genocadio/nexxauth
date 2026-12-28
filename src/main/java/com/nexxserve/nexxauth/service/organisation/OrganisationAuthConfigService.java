package com.nexxserve.nexxauth.service.organisation;

import com.nexxserve.nexxauth.service.orgauth.OrgStepEvents;
import com.nexxserve.nexxauth.service.notify.NexxnotifyClient;
import com.nexxserve.nexxauth.service.orgauth.OrganisationRefreshTokenService;
import com.nexxserve.nexxauth.service.verification.VerificationProperties;
import com.nexxserve.nexxauth.dto.request.UpdateOrganisationAuthConfigRequest;
import com.nexxserve.nexxauth.dto.response.OrganisationAuthConfigResponse;
import com.nexxserve.nexxauth.entity.CodeIpBinding;
import com.nexxserve.nexxauth.entity.OrgUserAction;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationAuthConfig;
import com.nexxserve.nexxauth.entity.OrganisationPasswordHistory;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.repository.OrganisationAuthConfigRepository;
import com.nexxserve.nexxauth.repository.OrganisationPasswordHistoryRepository;
import com.nexxserve.nexxauth.repository.OrganisationUserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Organisation-level authentication settings and password policy. One config
 * row per organisation (created lazily with defaults); the rules apply whenever
 * a password is set for an org user - admin create/update, org register - and
 * are enforced at org login (length, reuse history, expiration). The platform
 * auth flow is untouched: this is organisation-scoped only.
 */
@Service
public class OrganisationAuthConfigService {

    /** Accounts per bulk statement. */
    private static final int SLICE = 1000;

    private final OrganisationAuthConfigRepository configRepository;
    private final OrganisationPasswordHistoryRepository historyRepository;
    private final OrganisationUserRepository userRepository;
    private final OrganisationRefreshTokenService refreshTokenService;
    private final EntityManager entityManager;
    private final PasswordEncoder passwordEncoder;
    private final NexxnotifyClient nexxnotifyClient;
    private final PasswordPolicyService passwordPolicyService;
    private final VerificationProperties verificationProperties;

    private final OrgStepEvents stepEvents;

    public OrganisationAuthConfigService(OrganisationAuthConfigRepository configRepository,
                                         OrganisationPasswordHistoryRepository historyRepository,
                                         OrganisationUserRepository userRepository,
                                         OrganisationRefreshTokenService refreshTokenService,
                                         EntityManager entityManager,
                                         PasswordEncoder passwordEncoder,
                                         NexxnotifyClient nexxnotifyClient,
                                         PasswordPolicyService passwordPolicyService,
                                         VerificationProperties verificationProperties, OrgStepEvents stepEvents) {
        this.stepEvents = stepEvents;
        this.configRepository = configRepository;
        this.historyRepository = historyRepository;
        this.userRepository = userRepository;
        this.refreshTokenService = refreshTokenService;
        this.entityManager = entityManager;
        this.passwordEncoder = passwordEncoder;
        this.nexxnotifyClient = nexxnotifyClient;
        this.passwordPolicyService = passwordPolicyService;
        this.verificationProperties = verificationProperties;
    }

    /** The organisation's config, lazily created with defaults if missing. The
     * creation is double-checked under a lock on the organisation row so two
     * concurrent first accesses cannot race into a unique-constraint 409. */
    @Transactional
    public OrganisationAuthConfig configOf(Organisation organisation) {
        return configRepository.findByOrganisationId(organisation.getId())
                .orElseGet(() -> createConfig(organisation));
    }

    private OrganisationAuthConfig createConfig(Organisation organisation) {
        // Serialize concurrent lazy creation for this organisation on its own
        // (always present) row, then re-check: the other transaction has either
        // committed its insert or is waiting behind us.
        entityManager.lock(managed(organisation), LockModeType.PESSIMISTIC_WRITE);
        return configRepository.findByOrganisationId(organisation.getId())
                .orElseGet(() -> {
                    OrganisationAuthConfig config = new OrganisationAuthConfig();
                    config.setOrganisation(organisation);
                    return configRepository.save(config);
                });
    }

    /** Returns a managed instance of {@code organisation} (merge is a no-op for
     * an already-managed entity and never creates a duplicate in the session). */
    private Organisation managed(Organisation organisation) {
        return entityManager.merge(organisation);
    }

    /**
     * Not read-only: a fresh org has no config row yet, so this lazily creates
     * the defaults (Postgres rejects inserts in read-only transactions).
     */
    @Transactional
    public OrganisationAuthConfigResponse get(Organisation organisation) {
        return toResponse(configOf(organisation));
    }

    @Transactional
    public OrganisationAuthConfigResponse update(Organisation organisation,
                                                 UpdateOrganisationAuthConfigRequest request) {
        OrganisationAuthConfig config = configOf(organisation);
        boolean wasEmailVerificationActive = config.isEmailVerificationEnabled()
                || config.isRequireEmailVerificationOnRegister();
        boolean wasPhoneVerificationActive = config.isPhoneVerificationEnabled()
                || config.isRequirePhoneVerificationOnRegister();

        if (request.authType() != null) {
            config.setAuthType(request.authType());
        }
        if (request.passwordEnabled() != null) {
            config.setPasswordEnabled(request.passwordEnabled());
        }
        if (request.passwordMinLength() != null) {
            config.setPasswordMinLength(request.passwordMinLength());
        }
        if (request.passwordMaxLength() != null) {
            config.setPasswordMaxLength(request.passwordMaxLength());
        }
        if (request.passwordExpirationDays() != null) {
            config.setPasswordExpirationDays(request.passwordExpirationDays());
        }
        if (request.passwordHistoryCount() != null) {
            config.setPasswordHistoryCount(request.passwordHistoryCount());
        }
        if (request.passwordRequireUppercase() != null) config.setPasswordRequireUppercase(request.passwordRequireUppercase());
        if (request.passwordRequireLowercase() != null) config.setPasswordRequireLowercase(request.passwordRequireLowercase());
        if (request.passwordRequireDigit() != null) config.setPasswordRequireDigit(request.passwordRequireDigit());
        if (request.passwordRequireSymbol() != null) config.setPasswordRequireSymbol(request.passwordRequireSymbol());
        if (request.passwordDisallowIdentifier() != null) config.setPasswordDisallowIdentifier(request.passwordDisallowIdentifier());
        if (request.passwordBreachedCheckEnabled() != null) config.setPasswordBreachedCheckEnabled(request.passwordBreachedCheckEnabled());
        if (request.passwordExpiryMessage() != null) config.setPasswordExpiryMessage(blankToNull(request.passwordExpiryMessage()));
        if (request.passwordRotationMessage() != null) config.setPasswordRotationMessage(blankToNull(request.passwordRotationMessage()));
        if (request.emailVerificationEnabled() != null) {
            config.setEmailVerificationEnabled(request.emailVerificationEnabled());
            if (!request.emailVerificationEnabled() && request.requireEmailVerificationOnRegister() == null) {
                config.setRequireEmailVerificationOnRegister(false);
            }
        }
        if (request.phoneVerificationEnabled() != null) {
            config.setPhoneVerificationEnabled(request.phoneVerificationEnabled());
            if (!request.phoneVerificationEnabled() && request.requirePhoneVerificationOnRegister() == null) {
                config.setRequirePhoneVerificationOnRegister(false);
            }
        }
        if (request.passwordResetEnabled() != null) {
            config.setPasswordResetEnabled(request.passwordResetEnabled());
        }
        if (request.codeIpBinding() != null) {
            config.setCodeIpBinding(request.codeIpBinding() == CodeIpBinding.DEFAULT ? null : request.codeIpBinding());
        }
        if (request.otpLoginEnabled() != null) {
            config.setOtpLoginEnabled(request.otpLoginEnabled());
        }
        if (request.twoFactorEnabled() != null) {
            config.setTwoFactorEnabled(request.twoFactorEnabled());
        }
        if (request.verificationMode() != null) {
            config.setVerificationMode(request.verificationMode());
        }
        if (request.requireEmailVerificationOnRegister() != null) {
            config.setRequireEmailVerificationOnRegister(request.requireEmailVerificationOnRegister());
            if (request.requireEmailVerificationOnRegister()) {
                config.setEmailVerificationEnabled(true);
            }
        }
        if (request.requirePhoneVerificationOnRegister() != null) {
            config.setRequirePhoneVerificationOnRegister(request.requirePhoneVerificationOnRegister());
            if (request.requirePhoneVerificationOnRegister()) {
                config.setPhoneVerificationEnabled(true);
            }
        }
        validateConfig(config);
        OrganisationAuthConfig saved = configRepository.save(config);

        boolean isEmailVerificationActive = saved.isEmailVerificationEnabled()
                || saved.isRequireEmailVerificationOnRegister();
        boolean isPhoneVerificationActive = saved.isPhoneVerificationEnabled()
                || saved.isRequirePhoneVerificationOnRegister();

        boolean enforceEmail = Boolean.TRUE.equals(request.enforceEmailVerificationForExistingUsers());
        boolean enforcePhone = Boolean.TRUE.equals(request.enforcePhoneVerificationForExistingUsers());
        if (enforceEmail || enforcePhone) {
            int graceDays = request.verificationGraceDays() == null ? 0 : request.verificationGraceDays();
            enforceExistingUserVerification(organisation, enforceEmail, enforcePhone, graceDays);
        }

        boolean clearEmail = wasEmailVerificationActive && !isEmailVerificationActive;
        boolean clearPhone = wasPhoneVerificationActive && !isPhoneVerificationActive;
        if (clearEmail || clearPhone) {
            clearExistingUserVerificationObligations(organisation, clearEmail, clearPhone);
        }

        return toResponse(saved);
    }

    /**
     * Asks every live account with an unverified email (and/or phone) to verify
     * it. With no grace period they must at their next login, and are signed out
     * so it applies; with one, they keep their sessions and are told the
     * deadline until it passes. Done in bulk, a slice of accounts at a time, so
     * the organisation's size does not decide how much is loaded.
     */
    private void enforceExistingUserVerification(Organisation organisation, boolean enforceEmail, boolean enforcePhone,
                                                 int graceDays) {
        Long orgId = organisation.getId();
        Instant now = Instant.now();
        Instant due = graceDays > 0 ? now.plus(java.time.Duration.ofDays(graceDays)) : null;
        String dataHash = UUID.randomUUID().toString();
        Set<Long> changed = new LinkedHashSet<>();
        if (enforceEmail) {
            List<Long> ids = userRepository.findIdsToRequireEmailVerification(orgId);
            inSlices(ids, slice -> userRepository.requireEmailVerification(slice, dataHash, now, due));
            changed.addAll(ids);
            stepEvents.forUsers(organisation, OrgStepEvents.REQUIRED_FOR_USERS, OrgUserAction.VERIFY_EMAIL, due,
                    ids.size());
        }
        if (enforcePhone) {
            List<Long> ids = userRepository.findIdsToRequirePhoneVerification(orgId);
            inSlices(ids, slice -> userRepository.requirePhoneVerification(slice, dataHash, now, due));
            changed.addAll(ids);
            stepEvents.forUsers(organisation, OrgStepEvents.REQUIRED_FOR_USERS, OrgUserAction.VERIFY_PHONE, due,
                    ids.size());
        }
        if (due == null) {
            inSlices(List.copyOf(changed), refreshTokenService::revokeAllForUsers);
        }
    }

    /** Drops the "verify at next login" obligations once verification is turned off. */
    private void clearExistingUserVerificationObligations(Organisation organisation, boolean clearEmail, boolean clearPhone) {
        Instant now = Instant.now();
        String dataHash = UUID.randomUUID().toString();
        if (clearEmail) {
            stepEvents.forUsers(organisation, OrgStepEvents.REMOVED_FOR_USERS, OrgUserAction.VERIFY_EMAIL, null,
                    userRepository.clearEmailVerificationRequirement(organisation.getId(), dataHash, now));
        }
        if (clearPhone) {
            stepEvents.forUsers(organisation, OrgStepEvents.REMOVED_FOR_USERS, OrgUserAction.VERIFY_PHONE, null,
                    userRepository.clearPhoneVerificationRequirement(organisation.getId(), dataHash, now));
        }
    }

    /** Hands {@code ids} on {@value #SLICE} at a time, keeping each statement's parameter list bounded. */
    private static void inSlices(List<Long> ids, Consumer<List<Long>> action) {
        for (int from = 0; from < ids.size(); from += SLICE) {
            action.accept(ids.subList(from, Math.min(from + SLICE, ids.size())));
        }
    }

    /**
     * Sets a user's password: validates the org's rules (length, byte bound,
     * reuse history), encodes, stamps the change time and auth type, and
     * records the previous hash in the history (trimmed to the configured
     * depth). Clears nothing - pass a blank raw to {@link #clearAuth} instead.
     */
    @Transactional
    public void setPassword(OrganisationUser user, String rawPassword) {
        OrganisationAuthConfig config = configOf(user.getOrganisation());
        validateNewPassword(config, user, rawPassword);
        String previousHash = user.getPasswordHash();
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setPasswordChangedAt(Instant.now());
        if (user.getAuthType() == null) {
            user.setAuthType(config.getAuthType());
        }
        if (previousHash != null && config.getPasswordHistoryCount() > 0) {
            recordHistory(user, previousHash);
            trimHistory(user.getId(), config.getPasswordHistoryCount());
        }
    }

    /** Removes the user's auth (password + type): they can no longer log in. */
    @Transactional
    public void clearAuth(OrganisationUser user) {
        user.setPasswordHash(null);
        user.setAuthType(null);
        user.setPasswordChangedAt(null);
        historyRepository.deleteByUserIdAndIdNotIn(user.getId(), Set.of());
    }

    /** True when the password has passed the org's expiration window. */
    public boolean isPasswordExpired(OrganisationAuthConfig config, OrganisationUser user) {
        if (config.getPasswordExpirationDays() <= 0 || user.getPasswordChangedAt() == null) {
            return false;
        }
        return user.getPasswordChangedAt()
                .plus(Duration.ofDays(config.getPasswordExpirationDays()))
                .isBefore(Instant.now());
    }

    private void validateNewPassword(OrganisationAuthConfig config, OrganisationUser user, String raw) {
        passwordPolicyService.validate(config, user, raw);
        if (config.getPasswordHistoryCount() > 0 && matchesHistory(config, user, raw)) {
            throw new BadRequestException("Password was used recently. Choose a different password");
        }
    }

    private boolean matchesHistory(OrganisationAuthConfig config, OrganisationUser user, String raw) {
        String current = user.getPasswordHash();
        if (current != null && passwordEncoder.matches(raw, current)) {
            return true;
        }
        return historyRepository.findByUserIdOrderByCreatedAtDesc(user.getId()).stream()
                .limit(config.getPasswordHistoryCount())
                .anyMatch(entry -> passwordEncoder.matches(raw, entry.getPasswordHash()));
    }

    private void recordHistory(OrganisationUser user, String hash) {
        OrganisationPasswordHistory entry = new OrganisationPasswordHistory();
        entry.setUser(user);
        entry.setPasswordHash(hash);
        historyRepository.save(entry);
    }

    private void trimHistory(Long userId, int keep) {
        List<OrganisationPasswordHistory> recent = historyRepository.findByUserIdOrderByCreatedAtDesc(userId);
        if (recent.size() <= keep) {
            return;
        }
        List<Long> keepIds = recent.stream().limit(keep).map(OrganisationPasswordHistory::getId).toList();
        historyRepository.deleteByUserIdAndIdNotIn(userId, keepIds);
    }

    private void validateConfig(OrganisationAuthConfig config) {
        if (config.getPasswordMinLength() > config.getPasswordMaxLength()) {
            throw new BadRequestException("Password minimum length cannot exceed maximum length");
        }
        // 2FA sits on top of a password: without one there is nothing to gate.
        if (config.isTwoFactorEnabled() && !config.isPasswordEnabled()) {
            throw new BadRequestException("Two-factor authentication requires password authentication to be enabled");
        }
    }

    private OrganisationAuthConfigResponse toResponse(OrganisationAuthConfig config) {
        return new OrganisationAuthConfigResponse(
                config.getAuthType(),
                config.isPasswordEnabled(),
                config.getPasswordMinLength(),
                config.getPasswordMaxLength(),
                config.getPasswordExpirationDays(),
                config.getPasswordHistoryCount(),
                config.isEmailVerificationEnabled(),
                config.isPhoneVerificationEnabled(),
                config.isPasswordResetEnabled(),
                config.isOtpLoginEnabled(),
                config.isTwoFactorEnabled(),
                config.getVerificationMode(),
                config.isRequireEmailVerificationOnRegister(),
                config.isRequirePhoneVerificationOnRegister(),
                nexxnotifyClient.isConfigured(),
                config.isPasswordRequireUppercase(),
                config.isPasswordRequireLowercase(),
                config.isPasswordRequireDigit(),
                config.isPasswordRequireSymbol(),
                config.isPasswordDisallowIdentifier(),
                config.isPasswordBreachedCheckEnabled(),
                config.getPasswordExpiryMessage(),
                config.getPasswordRotationMessage(),
                config.getCodeIpBinding() == null ? CodeIpBinding.DEFAULT : config.getCodeIpBinding(),
                serverCodeIpBinding());
    }

    /** The IP rule for {@code organisation}'s requested codes: its own choice, else the server's. */
    public CodeIpBinding effectiveCodeIpBinding(OrganisationAuthConfig config) {
        return config.getCodeIpBinding() != null ? config.getCodeIpBinding() : serverCodeIpBinding();
    }

    /** The server's {@code app.verification.ip-binding}. */
    private CodeIpBinding serverCodeIpBinding() {
        return switch (verificationProperties.getIpBinding()) {
            case EXACT -> CodeIpBinding.EXACT;
            case NETWORK -> CodeIpBinding.NETWORK;
            case OFF -> CodeIpBinding.OFF;
        };
    }

    private static String blankToNull(String value) {
        if (value == null) return null;
        String t = value.trim();
        return t.isEmpty() ? null : t;
    }
}
