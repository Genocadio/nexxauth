package com.nexxserve.nexxauth.dto.request;

import com.nexxserve.nexxauth.entity.ClientService;
import com.nexxserve.nexxauth.entity.RoleRestrictionMode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.Map;
import java.util.Set;

/**
 * Update a client. The type cannot be changed. Turning {@code requireAuthentication}
 * on for an auth-capable client generates a fresh token; turning it off clears it.
 */
public record UpdateOrganisationClientRequest(

        @Size(max = 100, message = "Name must be at most 100 characters")
        String name,

        Boolean requireAuthentication,

        Boolean enabled,

        @Size(max = 50, message = "Settings must contain at most 50 entries")
        Map<String, String> settings,

        // --- session overrides (null = no change, use -1 to clear back to org default) ---

        Long accessTokenTtlSeconds,

        Long refreshTokenTtlSeconds,

        Integer maxSessionsPerUser,

        // --- per-client login/register restrictions ---

        Boolean allowRegister,

        Boolean allowLogin,

        @Size(max = 50, message = "At most 50 allowed roles")
        Set<@NotBlank(message = "Role name must not be blank") String> allowedRoles,

        /** How allowedRoles is interpreted: NONE (clear restrictions),
         *  ALLOWLIST (only these roles may login) or BLOCKLIST (these roles
         *  are prohibited). */
        RoleRestrictionMode roleRestrictionMode,

        // --- auth method / MFA policy ---
        @Size(max = 20, message = "At most 20 allowed auth methods")
        Set<@NotBlank(message = "Auth method must not be blank") String> allowedAuthMethods,
        Boolean requireMfa,

        // --- adaptive / risk controls ---
        @Size(max = 5000, message = "ipAllowlist too large")
        String ipAllowlist,
        @Size(max = 5000, message = "ipDenylist too large")
        String ipDenylist,
        @Size(max = 500, message = "allowedCountries too large")
        String allowedCountries,
        @Size(max = 500, message = "deniedCountries too large")
        String deniedCountries,
        Boolean captchaRequired,
        Boolean notifyNewDevice,
        Boolean notifySuspiciousLogin,

        /** Replaces the client's services; null leaves them unchanged. */
        Set<ClientService> services
) {
}
