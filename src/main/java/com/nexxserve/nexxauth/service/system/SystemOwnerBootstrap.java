package com.nexxserve.nexxauth.service.system;

import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.SystemOwner;
import com.nexxserve.nexxauth.repository.SystemOwnerRepository;
import com.nexxserve.nexxauth.security.system.SystemOwnerProperties;
import com.nexxserve.nexxauth.security.web.CorsProperties;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.util.Emails;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates the system owner named by {@code NEXXAUTH_SYSTEM_OWNER_EMAIL} at
 * startup. The owner never registers and has no password until they open the
 * one-time setup link written to the server log. Until then every start writes
 * a fresh link (the stored token is only a hash, so an old one cannot be shown
 * again); once a password is set nothing is logged.
 *
 * <p>A forgotten password is reset by whoever runs the server, never by email:
 * {@code NEXXAUTH_SYSTEM_OWNER_RESET_AT} clears a password set before that time.
 */
@Component
public class SystemOwnerBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SystemOwnerBootstrap.class);

    private final SystemOwnerProperties properties;
    private final SystemOwnerRepository owners;
    private final SystemOwnerSetupTokens setupTokens;
    private final CorsProperties cors;
    private final AuthAuditService audit;

    public SystemOwnerBootstrap(SystemOwnerProperties properties, SystemOwnerRepository owners,
                                SystemOwnerSetupTokens setupTokens, CorsProperties cors, AuthAuditService audit) {
        this.properties = properties;
        this.owners = owners;
        this.setupTokens = setupTokens;
        this.cors = cors;
        this.audit = audit;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (properties.email() == null || properties.email().isBlank()) {
            return;
        }
        String email = Emails.normalize(properties.email());
        SystemOwner owner = owners.findByEmail(email).orElseGet(() -> new SystemOwner(email));
        Instant now = Instant.now();
        resetIfRequested(owner, now);
        if (owner.hasPassword()) {
            return;
        }
        String token = setupTokens.issue(owner, now);
        owners.save(owner);
        log.warn("SYSTEM OWNER SETUP for {}: open {} within {} to choose the password. "
                + "The link works once; restarting before it is used replaces it.",
                email, setupLink(token), properties.setupTokenTtl().toHours() + " hours");
    }

    /**
     * Clears a password set before the requested reset time. Moving the password
     * time to now ends every owner session (their tokens carry the old one) and
     * makes later restarts leave the new password alone.
     */
    private void resetIfRequested(SystemOwner owner, Instant now) {
        Instant resetAt = resetTime();
        if (resetAt == null || !owner.hasPassword()) {
            return;
        }
        if (resetAt.isAfter(now)) {
            log.warn("NEXXAUTH_SYSTEM_OWNER_RESET_AT is in the future; the owner password was not reset");
            return;
        }
        Instant changed = owner.getPasswordChangedAt();
        if (changed != null && !changed.isBefore(resetAt)) {
            return;
        }
        owner.setPasswordHash(null);
        owner.setPasswordChangedAt(now);
        audit.logPersisted(LogLevel.WARN, LogCategory.SECURITY, AuthAuditService.SYSTEM_OWNER_PASSWORD_RESET,
                owner.getEmail(), null, null, "server reset requested for " + resetAt);
        log.warn("SYSTEM OWNER PASSWORD RESET for {}: the password is cleared and owner sessions ended",
                owner.getEmail());
    }

    private Instant resetTime() {
        String raw = properties.passwordResetAt();
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(raw.trim());
        } catch (DateTimeParseException e) {
            log.error("NEXXAUTH_SYSTEM_OWNER_RESET_AT is not a UTC time such as 2026-12-26T11:00:00Z; ignored");
            return null;
        }
    }

    private String setupLink(String token) {
        String origin = cors.getFrontendOrigin();
        String base = origin == null || origin.isBlank() ? "" : origin.replaceAll("/+$", "");
        // A fragment is never sent to a server, so the token stays out of access logs.
        return base + "/system/setup#token=" + token;
    }
}
