package com.nexxserve.nexxauth.security.system;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * System owner settings from {@code app.system-owner.*}.
 *
 * @param email           owner created at startup when no owner has it yet
 *                        ({@code NEXXAUTH_SYSTEM_OWNER_EMAIL}); blank creates none
 * @param sessionTtl      lifetime of an owner access token; there is no refresh token
 * @param setupTokenTtl   lifetime of the one-time setup link
 */
@ConfigurationProperties(prefix = "app.system-owner")
public record SystemOwnerProperties(String email, Duration sessionTtl, Duration setupTokenTtl) {

    public SystemOwnerProperties {
        sessionTtl = sessionTtl == null ? Duration.ofMinutes(30) : sessionTtl;
        setupTokenTtl = setupTokenTtl == null ? Duration.ofHours(24) : setupTokenTtl;
    }
}
