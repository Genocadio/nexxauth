package com.nexxserve.nexxauth.service.organisation;

import com.nexxserve.nexxauth.dto.response.EffectiveClientSettingsResponse;
import com.nexxserve.nexxauth.dto.response.EffectiveClientSettingsResponse.Inherited;
import com.nexxserve.nexxauth.dto.response.EffectiveClientSettingsResponse.Source;
import com.nexxserve.nexxauth.entity.ClientService;
import com.nexxserve.nexxauth.entity.OrganisationClient;
import com.nexxserve.nexxauth.entity.OrganisationClientLink;
import com.nexxserve.nexxauth.entity.OrganisationSessionSettings;
import com.nexxserve.nexxauth.entity.RoleRestrictionMode;
import com.nexxserve.nexxauth.mapper.OrganisationClientMapper;
import com.nexxserve.nexxauth.security.web.NetworkRules;

import java.util.List;
import java.util.Set;

/** Resolves a client's settings against its organisation's, as sign-in applies them. */
final class EffectiveClientSettings {

    private EffectiveClientSettings() {
    }

    static EffectiveClientSettingsResponse of(OrganisationClient client, OrganisationSessionSettings defaults,
                                              List<OrganisationClientLink> links, OrganisationClientMapper mapper) {
        RoleRestrictionMode mode = client.getRoleRestrictionMode() == null
                ? RoleRestrictionMode.NONE : client.getRoleRestrictionMode();
        return new EffectiveClientSettingsResponse(
                client.getClientKey(), client.getType(), client.isEnabled(), client.isRequireAuthentication(),
                ClientService.effective(client.getType(), client.getServices()),
                inherit(client.getAccessTokenTtlSeconds(), defaults.getAccessTokenTtlSeconds()),
                inherit(client.getRefreshTokenTtlSeconds(), defaults.getRefreshTokenTtlSeconds()),
                inherit(client.getMaxSessionsPerUser(), defaults.getMaxSessionsPerUser()),
                client.isAllowLogin(), client.isAllowRegister(), client.isCaptchaRequired(), client.isRequireMfa(),
                mapper.splitRoles(client.getAllowedAuthMethods()),
                mode,
                mode == RoleRestrictionMode.NONE ? Set.of() : mapper.splitRoles(client.getAllowedRoles()),
                NetworkRules.tokens(client.getIpAllowlist()),
                NetworkRules.tokens(client.getIpDenylist()),
                List.copyOf(NetworkRules.countrySet(client.getAllowedCountries())),
                List.copyOf(NetworkRules.countrySet(client.getDeniedCountries())),
                links.stream().filter(OrganisationClientLink::isAllowCors).map(OrganisationClientLink::getOrigin)
                        .toList());
    }

    private static <T> Inherited<T> inherit(T own, T organisation) {
        return own != null ? new Inherited<>(own, Source.CLIENT) : new Inherited<>(organisation, Source.ORGANISATION);
    }
}
