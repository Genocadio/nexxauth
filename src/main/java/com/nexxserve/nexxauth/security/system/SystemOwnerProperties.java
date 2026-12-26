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
 * @param passwordResetAt a past UTC time ({@code NEXXAUTH_SYSTEM_OWNER_RESET_AT}, e.g.
 *                        {@code 2026-12-26T11:00:00Z}): a password set before it is
 *                        cleared at startup and a new setup link is logged; blank resets nothing
 */
@ConfigurationProperties(prefix = "app.system-owner")
public record SystemOwnerProperties(String email, Duration sessionTtl, Duration setupTokenTtl,
                                    String passwordResetAt) {

    public SystemOwnerProperties {
        sessionTtl = sessionTtl == null ? Duration.ofMinutes(30) : sessionTtl;
        setupTokenTtl = setupTokenTtl == null ? Duration.ofHours(24) : setupTokenTtl;
    }
}
