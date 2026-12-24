package com.nexxserve.nexxauth.service.platform;

import com.nexxserve.nexxauth.security.lockout.AccountLockoutService;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.dto.request.ChangePasswordRequest;
import com.nexxserve.nexxauth.dto.request.LoginRequest;
import com.nexxserve.nexxauth.dto.request.RegisterRequest;
import com.nexxserve.nexxauth.dto.request.UpdateProfileRequest;
import com.nexxserve.nexxauth.dto.response.AuthResponse;
import com.nexxserve.nexxauth.dto.response.PlatformUserResponse;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.PlatformUser;
import com.nexxserve.nexxauth.exception.BadRequestException;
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

    public AuthService(PlatformUserRepository platformUserRepository,
                       PlatformMembershipRepository membershipRepository,
                       RefreshTokenService refreshTokenService, JwtService jwtService, JwtProperties jwtProperties,
                       PasswordEncoder passwordEncoder, PlatformUserMapper platformUserMapper,
                       AuthAuditService audit, AuthTiming authTiming,
                       AccountLockoutService accountLockout) {
        this.accountLockout = accountLockout;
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
    public AuthResponse register(RegisterRequest request) {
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
        return issueTokens(saved);
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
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
        return issueTokens(user);
    }

    @Transactional
    public AuthResponse refresh(String rawRefreshToken) {
        var rotation = refreshTokenService.rotateWithSubject(rawRefreshToken);
        audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.PLATFORM_REFRESH,
                rotation.subject().getEmail(), null, null, null);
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
                membershipRepository.findByPlatformUserIdOrderByCreatedAtAsc(user.getId()));
    }

    private PlatformUser findById(Long id) {
        return platformUserRepository.findById(id)
                .orElseThrow(() -> ResourceNotFoundException.of("User", id));
    }
}
