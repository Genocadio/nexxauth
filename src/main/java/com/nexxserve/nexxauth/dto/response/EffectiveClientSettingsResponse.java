package com.nexxserve.nexxauth.dto.response;

import com.nexxserve.nexxauth.entity.ClientService;
import com.nexxserve.nexxauth.entity.ClientType;
import com.nexxserve.nexxauth.entity.RoleRestrictionMode;

import java.util.List;
import java.util.Set;

/**
 * What a client really does once the organisation's defaults are filled in.
 * Empty lists mean "no restriction". Roles can add to {@code requireMfa} and
 * narrow {@code allowedAuthMethods} per user; this shows the client's part.
 */
public record EffectiveClientSettingsResponse(
        String clientKey,
        ClientType type,
        boolean enabled,
        boolean requireAuthentication,
        /** Services the client can really use (never more than its type allows). */
        Set<ClientService> services,
        Inherited<Long> accessTokenTtlSeconds,
        Inherited<Long> refreshTokenTtlSeconds,
        Inherited<Integer> maxSessionsPerUser,
        boolean allowLogin,
        boolean allowRegister,
        boolean captchaRequired,
        boolean requireMfa,
        Set<String> allowedAuthMethods,
        RoleRestrictionMode roleRestrictionMode,
        Set<String> restrictedRoles,
        List<String> ipAllowlist,
        List<String> ipDenylist,
        List<String> allowedCountries,
        List<String> deniedCountries,
        /** Browser origins that get CORS headers for this client. */
        List<String> corsOrigins
) {

    /** A value and whether the client set it or it comes from the organisation. */
    public record Inherited<T>(T value, Source source) {
    }

    public enum Source { CLIENT, ORGANISATION }
}
