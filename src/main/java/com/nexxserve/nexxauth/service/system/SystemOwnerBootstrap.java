package com.nexxserve.nexxauth.service.system;

import com.nexxserve.nexxauth.entity.SystemOwner;
import com.nexxserve.nexxauth.repository.SystemOwnerRepository;
import com.nexxserve.nexxauth.security.system.SystemOwnerProperties;
import com.nexxserve.nexxauth.security.web.CorsProperties;
import com.nexxserve.nexxauth.util.Emails;
import java.time.Instant;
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
 */
@Component
public class SystemOwnerBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SystemOwnerBootstrap.class);

    private final SystemOwnerProperties properties;
    private final SystemOwnerRepository owners;
    private final SystemOwnerSetupTokens setupTokens;
    private final CorsProperties cors;

    public SystemOwnerBootstrap(SystemOwnerProperties properties, SystemOwnerRepository owners,
                                SystemOwnerSetupTokens setupTokens, CorsProperties cors) {
        this.properties = properties;
        this.owners = owners;
        this.setupTokens = setupTokens;
        this.cors = cors;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (properties.email() == null || properties.email().isBlank()) {
            return;
        }
        String email = Emails.normalize(properties.email());
        SystemOwner owner = owners.findByEmail(email).orElseGet(() -> new SystemOwner(email));
        if (owner.hasPassword()) {
            return;
        }
        String token = setupTokens.issue(owner, Instant.now());
        owners.save(owner);
        log.warn("SYSTEM OWNER SETUP for {}: open {} within {} to choose the password. "
                + "The link works once; restarting before it is used replaces it.",
                email, setupLink(token), properties.setupTokenTtl().toHours() + " hours");
    }

    private String setupLink(String token) {
        String origin = cors.getFrontendOrigin();
        String base = origin == null || origin.isBlank() ? "" : origin.replaceAll("/+$", "");
        // A fragment is never sent to a server, so the token stays out of access logs.
        return base + "/system/setup#token=" + token;
    }
}
