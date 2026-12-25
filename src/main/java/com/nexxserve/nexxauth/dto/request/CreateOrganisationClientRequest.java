package com.nexxserve.nexxauth.dto.request;

import com.nexxserve.nexxauth.entity.ClientService;
import io.swagger.v3.oas.annotations.media.Schema;
import com.nexxserve.nexxauth.entity.ClientType;
import com.nexxserve.nexxauth.entity.RoleRestrictionMode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Map;
import java.util.Set;

/**
 * Create a client. {@code type} is immutable after creation. The type drives
 * {@code requireAuthentication}: WEB is always false, SERVER always true, and
 * the mobile app types take the supplied value (default false). Only
 * auth-required clients get a static token, generated server-side and shown in
 * the create response exactly once.
 */
public record CreateOrganisationClientRequest(

        @NotBlank(message = "Name is required")
        @Size(max = 100, message = "Name must be at most 100 characters")
        String name,

        @NotNull(message = "Type is required")
        ClientType type,

        Boolean requireAuthentication,

        Boolean enabled,

        @Size(max = 50, message = "Settings must contain at most 50 entries")
        Map<String, String> settings,

        // --- session overrides (null = use org defaults) ---

        Long accessTokenTtlSeconds,

        Long refreshTokenTtlSeconds,

        /** Concurrent-session limit for this client. Must be >= 1: a limit of 0
         * (or negative) is rejected here so it can never reach the eviction loop,
         * where it would otherwise throw on every login. Null = org default. */
        @Min(value = 1, message = "maxSessionsPerUser must be at least 1")
        @Max(value = 1000, message = "maxSessionsPerUser must be at most 1000")
        Integer maxSessionsPerUser,

        // --- per-client login/register restrictions ---

        Boolean allowRegister,

        Boolean allowLogin,

        @Size(max = 50, message = "At most 50 allowed roles")
        Set<@NotBlank(message = "Role name must not be blank") String> allowedRoles,

        /** How allowedRoles is interpreted: NONE (no restriction, default),
         *  ALLOWLIST (only these roles may login) or BLOCKLIST (these roles
         *  are prohibited). */
        RoleRestrictionMode roleRestrictionMode,

        // --- auth method / MFA policy ---
        @Size(max = 20, message = "At most 20 allowed auth methods")
        Set<@NotBlank(message = "Auth method must not be blank") String> allowedAuthMethods,
        Boolean requireMfa,

        // --- adaptive / risk controls ---
        @Schema(description = "Addresses and ranges allowed to sign in; empty allows all", example = "10.0.0.0/8,203.0.113.7")
        @Size(max = 5000, message = "ipAllowlist too large")
        String ipAllowlist,
        @Size(max = 5000, message = "ipDenylist too large")
        String ipDenylist,
        @Schema(description = "Two-letter country codes allowed to sign in; empty allows all", example = "RW,KE")
        @Size(max = 500, message = "allowedCountries too large")
        String allowedCountries,
        @Size(max = 500, message = "deniedCountries too large")
        String deniedCountries,
        Boolean captchaRequired,
        Boolean notifyNewDevice,
        Boolean notifySuspiciousLogin,

        /** Organisation APIs the client may call with its token. Only SERVER clients may have
         * any; null gives the type's defaults (everything but PAYMENTS). */
        @Schema(example = "[\"USERS\", \"PAYMENTS\"]")
        Set<ClientService> services
) {
}
