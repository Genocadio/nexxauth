package com.nexxserve.nexxauth.service.platform;

import com.nexxserve.nexxauth.dto.request.AuthenticatorCodeRequest;
import com.nexxserve.nexxauth.dto.request.AuthenticatorSignInRequest;
import com.nexxserve.nexxauth.dto.request.CurrentPasswordRequest;
import com.nexxserve.nexxauth.dto.response.AuthenticatorSetupResponse;
import com.nexxserve.nexxauth.dto.response.RecoveryCodesResponse;
import com.nexxserve.nexxauth.entity.Role;
import java.util.List;
import com.nexxserve.nexxauth.dto.request.EmailVerificationCodeRequest;
import com.nexxserve.nexxauth.dto.request.EmailVerificationResendRequest;
import com.nexxserve.nexxauth.dto.request.PlatformPasswordResetConfirmRequest;
import com.nexxserve.nexxauth.dto.request.PlatformPasswordResetRequest;
import com.nexxserve.nexxauth.dto.response.EmailVerificationPending;
import com.nexxserve.nexxauth.dto.response.PlatformAuthOptionsResponse;
import com.nexxserve.nexxauth.dto.response.PlatformSignInResponse;
import java.time.Instant;
import com.nexxserve.nexxauth.security.lockout.AccountLockoutService;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.dto.request.ChangePasswordRequest;
import com.nexxserve.nexxauth.dto.request.PlatformTwoFactorRequest;
import com.nexxserve.nexxauth.dto.request.LoginRequest;
import com.nexxserve.nexxauth.dto.request.RegisterRequest;
import com.nexxserve.nexxauth.dto.request.UpdateProfileRequest;
import com.nexxserve.nexxauth.dto.response.AuthResponse;
import com.nexxserve.nexxauth.dto.response.PlatformUserResponse;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.PlatformUser;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.exception.RefreshTokenException;
import com.nexxserve.nexxauth.exception.ServiceUnavailableException;
import com.nexxserve.nexxauth.exception.ConflictException;
import com.nexxserve.nexxauth.exception.InvalidCredentialsException;
import com.nexxserve.nexxauth.exception.ResourceNotFoundException;
import com.nexxserve.nexxauth.mapper.PlatformUserMapper;
import com.nexxserve.nexxauth.repository.PlatformMembershipRepository;
import com.nexxserve.nexxauth.repository.PlatformUserRepository;
import com.nexxserve.nexxauth.security.lockout.AuthTiming;
import com.nexxserve.nexxauth.security.AuthenticatedUser;
import com.nexxserve.nexxauth.security.jwt.JwtProperties;
import com.nexxserve.nexxauth.security.jwt.JwtService;
import com.nexxserve.nexxauth.util.Emails;
import com.nexxserve.nexxauth.validation.PasswordValidator;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private final PlatformUserRepository platformUserRepository;
    private final PlatformMembershipRepository membershipRepository;
    private final RefreshTokenService refreshTokenService;
    private final JwtService jwtService;
    private final JwtProperties jwtProperties;
    private final PasswordEncoder passwordEncoder;
    private final PlatformUserMapper platformUserMapper;
    private final AuthAuditService audit;
    private final AuthTiming authTiming;
    private final AccountLockoutService accountLockout;
    private final PlatformEmailCodes emailCodes;
    private final PlatformAuthenticators authenticators;

    public AuthService(PlatformUserRepository platformUserRepository,
                       PlatformMembershipRepository membershipRepository,
                       RefreshTokenService refreshTokenService, JwtService jwtService, JwtProperties jwtProperties,
                       PasswordEncoder passwordEncoder, PlatformUserMapper platformUserMapper,
                       AuthAuditService audit, AuthTiming authTiming,
                       AccountLockoutService accountLockout, PlatformEmailCodes emailCodes,
                       PlatformAuthenticators authenticators) {
        this.authenticators = authenticators;
        this.accountLockout = accountLockout;
        this.emailCodes = emailCodes;
        this.platformUserRepository = platformUserRepository;
        this.membershipRepository = membershipRepository;
        this.refreshTokenService = refreshTokenService;
        this.jwtService = jwtService;
        this.jwtProperties = jwtProperties;
        this.passwordEncoder = passwordEncoder;
        this.platformUserMapper = platformUserMapper;
        this.audit = audit;
        this.authTiming = authTiming;
    }

    @Transactional
    public PlatformSignInResponse register(RegisterRequest request) {
        String email = Emails.normalize(request.email());
        if (platformUserRepository.existsByEmail(email)) {
            throw new ConflictException("A user with email " + email + " already exists");
        }
        PlatformUser user = platformUserMapper.toEntity(request);
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode(request.password()));
        PlatformUser saved = platformUserRepository.save(user);
        audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.PLATFORM_REGISTER,
                saved.getEmail(), null, null, null);
        return signIn(saved);
    }

    @Transactional
    public PlatformSignInResponse login(LoginRequest request) {
        String email = Emails.normalize(request.email());
        PlatformUser user = platformUserRepository.findByEmail(email)
                .orElseThrow(() -> {
                    audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, AuthAuditService.PLATFORM_LOGIN_FAILURE,
                            email, null, null, "unknown_email");
                    authTiming.equalsUnknown(request.password());
                    return new InvalidCredentialsException();
                });
        // Per-account lockout (the per-IP rate limit alone lets an attacker
        // spread guesses over many IPs). A locked account gets the same answer
        // and timing as a wrong password, so the lock reveals nothing.
        boolean locked = accountLockout.isPlatformUserLocked(user.getId());
        boolean passwordMatches = passwordEncoder.matches(request.password(), user.getPassword());
        if (locked) {
            audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, AuthAuditService.PLATFORM_LOGIN_FAILURE,
                    email, null, null, "locked");
            throw new InvalidCredentialsException();
        }
        if (!passwordMatches) {
            if (accountLockout.recordPlatformUserFailure(user.getId())) {
                audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, AuthAuditService.ACCOUNT_LOCKED,
                        email, null, null, "platform");
            }
        }
        if (!user.isEnabled() || !passwordMatches) {
            audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, AuthAuditService.PLATFORM_LOGIN_FAILURE,
                    email, null, null, !user.isEnabled() ? "account_disabled" : "bad_password");
            if (!user.isEnabled()) {
                audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, AuthAuditService.PLATFORM_DISABLED,
                        email, null, null, null);
            }
            throw new InvalidCredentialsException();
        }
        accountLockout.clearPlatformUserFailures(user.getId());
        audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.PLATFORM_LOGIN_SUCCESS,
                email, null, null, null);
        return signIn(user);
    }

    /** What sign-in options the console offers. */
    public PlatformAuthOptionsResponse options() {
        boolean email = emailCodes.emailAvailable();
        return new PlatformAuthOptionsResponse(email, email);
    }

    /**
     * Finishes a sign-in that waited for the account's email: the code proves
     * it, the account is marked verified and gets its session.
     */
    // A wrong code's used-up try must stick: the rejection does not roll it back.
    @Transactional(noRollbackFor = BadRequestException.class)
    public AuthResponse verifyEmail(EmailVerificationCodeRequest request) {
        PlatformUser user = emailCodes.completeVerification(request.ticket(), request.code());
        if (!user.isEnabled()) {
            throw new InvalidCredentialsException();
        }
        boolean wasVerified = user.getEmailVerifiedAt() != null;
        markVerified(user);
        audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, wasVerified
                        ? AuthAuditService.PLATFORM_SIGN_IN_CODE_CONFIRMED : AuthAuditService.PLATFORM_EMAIL_VERIFIED,
                user.getEmail(), null, null, null);
        return issueTokens(user);
    }

    /**
     * Finishes a sign-in that waited for the authenticator app: its code, or
     * a recovery code (spent, and logged as a warning).
     */
    // A wrong code's used-up try must stick: the rejection does not roll it back.
    @Transactional(noRollbackFor = BadRequestException.class)
    public AuthResponse verifyAuthenticator(AuthenticatorSignInRequest request) {
        PlatformAuthenticators.Completed done;
        try {
            done = authenticators.complete(request.ticket(), request.code());
        } catch (BadRequestException e) {
            audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, AuthAuditService.PLATFORM_AUTHENTICATOR_FAILED,
                    null, null, null, e.getMessage());
            throw e;
        }
        PlatformUser user = done.user();
        if (!user.isEnabled() || accountLockout.isPlatformUserLocked(user.getId())) {
            throw new InvalidCredentialsException();
        }
        if (done.usedRecoveryCode()) {
            audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, AuthAuditService.PLATFORM_RECOVERY_CODE_USED,
                    user.getEmail(), null, null, "left=" + done.recoveryCodesLeft());
        } else {
            audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.PLATFORM_SIGN_IN_CODE_CONFIRMED,
                    user.getEmail(), null, null, "authenticator");
        }
        return issueTokens(user);
    }

    /** A new authenticator secret to scan, confirmed by the current password; not used until {@link #confirmAuthenticator}. */
    @Transactional
    public AuthenticatorSetupResponse setUpAuthenticator(AuthenticatedUser requester, CurrentPasswordRequest request) {
        PlatformUser user = withPassword(requester, request.currentPassword());
        return authenticators.begin(user);
    }

    /** Turns the authenticator on with its first code; the recovery codes are shown this once. */
    @Transactional
    public RecoveryCodesResponse confirmAuthenticator(AuthenticatedUser requester, AuthenticatorCodeRequest request) {
        PlatformUser user = findById(requester.id());
        List<String> codes = authenticators.confirm(user, request.code());
        audit.logPersisted(LogLevel.INFO, LogCategory.SECURITY, AuthAuditService.PLATFORM_AUTHENTICATOR_ADDED,
                user.getEmail(), null, null, null);
        return new RecoveryCodesResponse(codes);
    }

    /** New recovery codes, confirmed by the current password; the old ones stop working. */
    @Transactional
    public RecoveryCodesResponse replaceRecoveryCodes(AuthenticatedUser requester, CurrentPasswordRequest request) {
        PlatformUser user = withPassword(requester, request.currentPassword());
        List<String> codes = authenticators.replaceRecoveryCodes(user);
        audit.logPersisted(LogLevel.INFO, LogCategory.SECURITY, AuthAuditService.PLATFORM_RECOVERY_CODES_REPLACED,
                user.getEmail(), null, null, null);
        return new RecoveryCodesResponse(codes);
    }

    /**
     * Removes the authenticator app, confirmed by the current password. Where
     * two-step sign-in is required, emailed codes take over, so that needs email.
     */
    @Transactional
    public PlatformUserResponse removeAuthenticator(AuthenticatedUser requester, CurrentPasswordRequest request) {
        PlatformUser user = withPassword(requester, request.currentPassword());
        if (authenticators.enabled(user.getId()) && twoStepRequired(user) && !emailCodes.emailAvailable()) {
            throw new BadRequestException(
                    "Two-step sign-in is required and email codes cannot be sent: keep the authenticator app");
        }
        if (authenticators.remove(user)) {
            audit.logPersisted(LogLevel.INFO, LogCategory.SECURITY, AuthAuditService.PLATFORM_AUTHENTICATOR_REMOVED,
                    user.getEmail(), null, null, null);
        }
        return toResponse(user);
    }

    private PlatformUser withPassword(AuthenticatedUser requester, String currentPassword) {
        PlatformUser user = findById(requester.id());
        if (!passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw new InvalidCredentialsException();
        }
        return user;
    }

    /** A platform where the account is a super user requires two-step sign-in. */
    private boolean twoStepRequired(PlatformUser user) {
        return membershipRepository.existsByPlatformUserIdAndRoleAndPlatformSuperUserTwoStepRequiredTrue(
                user.getId(), Role.SUPER_USER);
    }

    /** Sends a new code for a sign-in waiting on email verification. */
    @Transactional
    public EmailVerificationPending resendEmailVerification(EmailVerificationResendRequest request) {
        requireEmail();
        return emailCodes.resendVerification(request.ticket());
    }

    /**
     * Emails a reset code to the account, if there is one and it is enabled.
     * The answer is the same either way, so it does not tell who has an account.
     */
    @Transactional
    public void requestPasswordReset(PlatformPasswordResetRequest request) {
        requireEmail();
        String email = Emails.normalize(request.email());
        platformUserRepository.findByEmail(email)
                .filter(PlatformUser::isEnabled)
                .ifPresentOrElse(user -> {
                    emailCodes.sendPasswordReset(user);
                    audit.logPersisted(LogLevel.INFO, LogCategory.AUTH,
                            AuthAuditService.PLATFORM_PASSWORD_RESET_REQUESTED, email, null, null, null);
                }, () -> audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY,
                        AuthAuditService.PLATFORM_PASSWORD_RESET_REQUESTED, email, null, null, "unknown_email"));
    }

    /**
     * Sets a new password with the emailed code. Every session of the account
     * ends, its failed sign-ins are forgotten, and its email counts as proved.
     */
    // A wrong code's used-up try must stick: the rejection does not roll it back.
    @Transactional(noRollbackFor = BadRequestException.class)
    public void confirmPasswordReset(PlatformPasswordResetConfirmRequest request) {
        requireEmail();
        String email = Emails.normalize(request.email());
        PlatformUser user = platformUserRepository.findByEmail(email)
                .filter(PlatformUser::isEnabled)
                .orElseThrow(() -> new BadRequestException("The code is wrong or has expired"));
        emailCodes.completePasswordReset(user, request.code());
        refreshTokenService.revokeAllForUser(user.getId());
        user.setPassword(passwordEncoder.encode(request.newPassword()));
        markVerified(user);
        accountLockout.clearPlatformUserFailures(user.getId());
        audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.PLATFORM_PASSWORD_RESET,
                email, null, null, null);
    }

    /**
     * A session, unless email can be sent and the account has not proved its
     * email yet: then a code goes out and the sign-in waits for it.
     */
    private PlatformSignInResponse signIn(PlatformUser user) {
        if (authenticators.enabled(user.getId())) {
            return PlatformSignInResponse.authenticatorCode(authenticators.challenge(user));
        }
        if (user.isTwoFactorEnabled() || twoStepRequired(user)) {
            // Fails closed: without email there is no second step, and the
            // system owner can still repair NexxNotify from their own console.
            if (!emailCodes.emailAvailable()) {
                throw new ServiceUnavailableException("Sign-in codes cannot be sent right now: try again later");
            }
            return PlatformSignInResponse.verifyEmail(emailCodes.startVerification(user));
        }
        if (user.getEmailVerifiedAt() == null && emailCodes.emailAvailable()) {
            return PlatformSignInResponse.verifyEmail(emailCodes.startVerification(user));
        }
        return PlatformSignInResponse.signedIn(issueTokens(user));
    }

    private void markVerified(PlatformUser user) {
        if (user.getEmailVerifiedAt() == null) {
            user.setEmailVerifiedAt(Instant.now());
        }
        platformUserRepository.save(user);
    }

    private void requireEmail() {
        if (!emailCodes.emailAvailable()) {
            throw new BadRequestException("Email codes are not available: NexxNotify cannot send email");
        }
    }

    /**
     * A new access token for the session. An account that has not proved its
     * email while codes can be sent gets none: it signs in again, which sends
     * the code, so a session from before email verification cannot outlive it.
     */
    @Transactional
    public AuthResponse refresh(String rawRefreshToken) {
        PlatformUser subject = refreshTokenService.resolveSubject(rawRefreshToken);
        if (subject.getEmailVerifiedAt() == null && emailCodes.emailAvailable()) {
            throw new RefreshTokenException("Email verification required: sign in again");
        }
        String lastIp = refreshTokenService.ipOf(rawRefreshToken);
        var rotation = refreshTokenService.rotateWithSubject(rawRefreshToken);
        audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.PLATFORM_REFRESH,
                rotation.subject().getEmail(), null, null, null);
        // The session may move (networks change), but a move is logged; the new
        // token records where it was refreshed from.
        String ip = RefreshTokenService.currentIp();
        if (lastIp != null && ip != null && !lastIp.equals(ip)) {
            audit.logPersisted(LogLevel.INFO, LogCategory.SECURITY, AuthAuditService.PLATFORM_REFRESH_IP_CHANGED,
                    rotation.subject().getEmail(), null, null, "from=" + lastIp + " to=" + ip);
        }
        return issueTokens(rotation.subject(), rotation.newToken());
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        refreshTokenService.findSubjectForAudit(rawRefreshToken).ifPresent(user ->
                audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.PLATFORM_LOGOUT,
                        user.getEmail(), null, null, null));
        refreshTokenService.revoke(rawRefreshToken);
    }

    @Transactional(readOnly = true)
    public PlatformUserResponse me(AuthenticatedUser requester) {
        return toResponse(findById(requester.id()));
    }

    @Transactional
    public PlatformUserResponse updateProfile(AuthenticatedUser requester, UpdateProfileRequest request) {
        PlatformUser user = findById(requester.id());
        if (request.firstName() != null) user.setFirstName(request.firstName());
        if (request.lastName() != null) user.setLastName(request.lastName());
        if (request.phone() != null) user.setPhone(request.phone());
        return toResponse(platformUserRepository.save(user));
    }

    /**
     * Turns the account's two-step sign-in on or off, confirmed by its current
     * password. Turning it on needs a proven email that codes can reach.
     */
    @Transactional
    public PlatformUserResponse setTwoFactor(AuthenticatedUser requester, PlatformTwoFactorRequest request) {
        PlatformUser user = findById(requester.id());
        if (!passwordEncoder.matches(request.currentPassword(), user.getPassword())) {
            throw new InvalidCredentialsException();
        }
        boolean enable = request.enabled();
        if (!enable && twoStepRequired(user) && !authenticators.enabled(user.getId())) {
            throw new BadRequestException(
                    "A platform you manage requires two-step sign-in: set up an authenticator app first");
        }
        if (enable && (user.getEmailVerifiedAt() == null || !emailCodes.emailAvailable())) {
            throw new BadRequestException(user.getEmailVerifiedAt() == null
                    ? "Verify your email first: the codes are sent to it"
                    : "Email codes are not available: NexxNotify cannot send email");
        }
        user.setTwoFactorEnabled(enable);
        platformUserRepository.save(user);
        audit.logPersisted(LogLevel.INFO, LogCategory.SECURITY, enable
                        ? AuthAuditService.PLATFORM_TWO_FACTOR_ENABLED : AuthAuditService.PLATFORM_TWO_FACTOR_DISABLED,
                user.getEmail(), null, null, null);
        return toResponse(user);
    }

    @Transactional
    public void changePassword(AuthenticatedUser requester, ChangePasswordRequest request) {
        PlatformUser user = findById(requester.id());
        if (!passwordEncoder.matches(request.currentPassword(), user.getPassword())) {
            throw new InvalidCredentialsException();
        }
        if (!new PasswordValidator().isValid(request.newPassword(), null)) {
            throw new BadRequestException("Password must be between 8 and 72 characters and at most 72 bytes (UTF-8)");
        }
        refreshTokenService.revokeAllForUser(user.getId());
        user.setPassword(passwordEncoder.encode(request.newPassword()));
        platformUserRepository.save(user);
        audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.PLATFORM_PASSWORD_CHANGED,
                user.getEmail(), null, null, null);
    }

    private AuthResponse issueTokens(PlatformUser user) {
        return issueTokens(user, refreshTokenService.issue(user));
    }

    private AuthResponse issueTokens(PlatformUser user, String refreshToken) {
        String accessToken = jwtService.generateAccessToken(user);
        PlatformUserResponse userResponse = toResponse(user);
        return AuthResponse.of(accessToken, refreshToken,
                jwtProperties.accessTokenTtl().toSeconds(), userResponse);
    }

    private PlatformUserResponse toResponse(PlatformUser user) {
        return platformUserMapper.toResponse(user,
                membershipRepository.findByPlatformUserIdOrderByCreatedAtAsc(user.getId()),
                authenticators.enabled(user.getId()), authenticators.recoveryCodesLeft(user.getId()),
                twoStepRequired(user));
    }

    private PlatformUser findById(Long id) {
        return platformUserRepository.findById(id)
                .orElseThrow(() -> ResourceNotFoundException.of("User", id));
    }
}
