package com.nexxserve.nexxauth.service.system;

import com.nexxserve.nexxauth.dto.request.SystemPasswordChangeRequest;
import com.nexxserve.nexxauth.dto.request.SystemSetupRequest;
import com.nexxserve.nexxauth.dto.request.SystemSignInRequest;
import com.nexxserve.nexxauth.dto.response.SystemSessionResponse;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.SystemOwner;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.exception.InvalidCredentialsException;
import com.nexxserve.nexxauth.repository.SystemOwnerRepository;
import com.nexxserve.nexxauth.security.lockout.AccountLockoutService;
import com.nexxserve.nexxauth.security.lockout.AuthTiming;
import com.nexxserve.nexxauth.security.system.SystemJwtService;
import com.nexxserve.nexxauth.security.system.SystemOwnerPrincipal;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.util.Emails;
import java.time.Instant;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * System owner sign-in, first-password setup and password change. Sign-in has
 * the platform console's protections: per-account lockout, the login rate
 * limit, and the same answer and timing for an unknown email, a wrong
 * password, a locked or disabled account and an owner still awaiting setup.
 */
@Service
public class SystemOwnerAuthService {

    private final SystemOwnerRepository owners;
    private final PasswordEncoder passwordEncoder;
    private final SystemJwtService jwtService;
    private final AccountLockoutService lockout;
    private final AuthTiming authTiming;
    private final AuthAuditService audit;

    public SystemOwnerAuthService(SystemOwnerRepository owners, PasswordEncoder passwordEncoder,
                                  SystemJwtService jwtService, AccountLockoutService lockout,
                                  AuthTiming authTiming, AuthAuditService audit) {
        this.owners = owners;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.lockout = lockout;
        this.authTiming = authTiming;
        this.audit = audit;
    }

    /** Not transactional: a failed attempt must keep its lockout count and audit entry. */
    public SystemSessionResponse signIn(SystemSignInRequest request) {
        String email = Emails.normalize(request.email());
        SystemOwner owner = owners.findByEmail(email).orElse(null);
        if (owner == null || !owner.hasPassword()) {
            authTiming.equalsUnknown(request.password());
            throw failure(email, owner == null ? "unknown_email" : "setup_pending");
        }
        boolean locked = lockout.isSystemOwnerLocked(owner.getId());
        boolean matches = passwordEncoder.matches(request.password(), owner.getPasswordHash());
        if (!matches && lockout.recordSystemOwnerFailure(owner.getId())) {
            audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, AuthAuditService.ACCOUNT_LOCKED,
                    email, null, null, "system_owner");
        }
        if (locked || !matches || !owner.isEnabled()) {
            throw failure(email, locked ? "locked" : !matches ? "bad_password" : "account_disabled");
        }
        lockout.clearSystemOwnerFailures(owner.getId());
        audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.SYSTEM_OWNER_SIGN_IN,
                email, null, null, null);
        return session(owner);
    }

    /** Sets the first password with the one-time token and signs the owner in. */
    @Transactional
    public SystemSessionResponse setUp(SystemSetupRequest request) {
        Instant now = Instant.now();
        SystemOwner owner = owners.findBySetupTokenHash(SystemOwnerSetupTokens.hash(request.token()))
                .filter(o -> o.getSetupTokenExpiresAt() != null && now.isBefore(o.getSetupTokenExpiresAt()))
                .filter(o -> !o.hasPassword())
                .orElseThrow(() -> new BadRequestException(
                        "This setup link is invalid or has expired; restart the server for a new one"));
        setPassword(owner, request.password(), now);
        owner.setSetupTokenHash(null);
        owner.setSetupTokenExpiresAt(null);
        audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.SYSTEM_OWNER_SETUP,
                owner.getEmail(), null, null, null);
        return session(owner);
    }

    @Transactional
    public SystemSessionResponse changePassword(SystemOwnerPrincipal principal, SystemPasswordChangeRequest request) {
        SystemOwner owner = owners.findById(principal.id()).orElseThrow(InvalidCredentialsException::new);
        if (!passwordEncoder.matches(request.currentPassword(), owner.getPasswordHash())) {
            throw new BadRequestException("Current password is incorrect");
        }
        setPassword(owner, request.newPassword(), Instant.now());
        audit.logPersisted(LogLevel.INFO, LogCategory.AUTH, AuthAuditService.SYSTEM_OWNER_PASSWORD_CHANGED,
                owner.getEmail(), null, null, null);
        return session(owner);
    }

    private void setPassword(SystemOwner owner, String password, Instant now) {
        owner.setPasswordHash(passwordEncoder.encode(password));
        owner.setPasswordChangedAt(now);
        owners.save(owner);
    }

    private SystemSessionResponse session(SystemOwner owner) {
        return new SystemSessionResponse(jwtService.issue(owner), jwtService.ttlSeconds(), owner.getEmail());
    }

    private InvalidCredentialsException failure(String email, String reason) {
        audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, AuthAuditService.SYSTEM_OWNER_SIGN_IN_FAILURE,
                email, null, null, reason);
        return new InvalidCredentialsException();
    }
}
