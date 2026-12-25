package com.nexxserve.nexxauth.service.organisation;

import com.nexxserve.nexxauth.dto.request.CreateOrganisationClientRequest;
import com.nexxserve.nexxauth.dto.request.UpdateOrganisationClientRequest;
import com.nexxserve.nexxauth.entity.ClientType;
import com.nexxserve.nexxauth.entity.OrganisationClient;
import com.nexxserve.nexxauth.entity.RoleRestrictionMode;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.mapper.OrganisationClientMapper;
import com.nexxserve.nexxauth.security.web.NetworkRules;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;

/**
 * Copies a create or update request onto a client, checking each value on the
 * way in: the type's authentication rule, its services, and the IP and country
 * lists. On update, a null field keeps the current value.
 */
@Component
class ClientSettingsApplier {

    private static final TypeReference<Map<String, String>> METADATA_TYPE = new TypeReference<>() {
    };

    private final OrganisationClientMapper clientMapper;
    private final ObjectMapper objectMapper;

    ClientSettingsApplier(OrganisationClientMapper clientMapper, ObjectMapper objectMapper) {
        this.clientMapper = clientMapper;
        this.objectMapper = objectMapper;
    }

    /** Fills a new client of {@code request.type()}. */
    void applyNew(OrganisationClient client, CreateOrganisationClientRequest request) {
        rejectForcedTypeConflict(request.type(), request.requireAuthentication());
        client.setRequireAuthentication(requiresAuthentication(request.type(), request.requireAuthentication()));
        client.setEnabled(request.enabled() == null || request.enabled());
        client.setSettings(writeMetadata(request.settings()));
        client.setAccessTokenTtlSeconds(request.accessTokenTtlSeconds());
        client.setRefreshTokenTtlSeconds(request.refreshTokenTtlSeconds());
        client.setMaxSessionsPerUser(request.maxSessionsPerUser());
        client.setAllowRegister(request.allowRegister() == null || request.allowRegister());
        client.setAllowLogin(request.allowLogin() == null || request.allowLogin());
        client.setAllowedRoles(clientMapper.joinRoles(request.allowedRoles()));
        client.setRoleRestrictionMode(request.roleRestrictionMode() != null
                ? request.roleRestrictionMode() : RoleRestrictionMode.NONE);
        client.setAllowedAuthMethods(clientMapper.joinRoles(request.allowedAuthMethods()));
        client.setRequireMfa(Boolean.TRUE.equals(request.requireMfa()));
        client.setIpAllowlist(NetworkRules.ipRules(request.ipAllowlist(), "ipAllowlist"));
        client.setIpDenylist(NetworkRules.ipRules(request.ipDenylist(), "ipDenylist"));
        client.setAllowedCountries(NetworkRules.countries(request.allowedCountries(), "allowedCountries"));
        client.setDeniedCountries(NetworkRules.countries(request.deniedCountries(), "deniedCountries"));
        client.setCaptchaRequired(Boolean.TRUE.equals(request.captchaRequired()));
        client.setNotifyNewDevice(Boolean.TRUE.equals(request.notifyNewDevice()));
        client.setNotifySuspiciousLogin(Boolean.TRUE.equals(request.notifySuspiciousLogin()));
        client.setServices(ClientServices.forNewClient(request.type(), request.services()));
    }

    /** Applies the non-null fields of {@code request}, except the name and the authentication switch. */
    void applyChanges(OrganisationClient client, UpdateOrganisationClientRequest request) {
        if (request.enabled() != null) {
            client.setEnabled(request.enabled());
        }
        if (request.settings() != null) {
            client.setSettings(writeMetadata(request.settings()));
        }
        if (request.services() != null) {
            client.setServices(ClientServices.checked(client.getType(), request.services()));
        }
        applySessionChanges(client, request);
        applySignInChanges(client, request);
        applyNetworkChanges(client, request);
    }

    /** Whether a {@code type} client needs a token when {@code requested} was asked; rejects a contradiction. */
    boolean authenticationFor(ClientType type, Boolean requested) {
        rejectForcedTypeConflict(type, requested);
        return requiresAuthentication(type, requested);
    }

    Map<String, String> readMetadata(String stored) {
        if (stored == null || stored.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(stored, METADATA_TYPE);
        } catch (JacksonException e) {
            return Map.of();
        }
    }

    /** Session overrides: a value of zero or less clears it back to the organisation's default. */
    private static void applySessionChanges(OrganisationClient client, UpdateOrganisationClientRequest request) {
        if (request.accessTokenTtlSeconds() != null) {
            client.setAccessTokenTtlSeconds(positiveOrNull(request.accessTokenTtlSeconds()));
        }
        if (request.refreshTokenTtlSeconds() != null) {
            client.setRefreshTokenTtlSeconds(positiveOrNull(request.refreshTokenTtlSeconds()));
        }
        if (request.maxSessionsPerUser() != null) {
            client.setMaxSessionsPerUser(request.maxSessionsPerUser() > 0 ? request.maxSessionsPerUser() : null);
        }
    }

    private void applySignInChanges(OrganisationClient client, UpdateOrganisationClientRequest request) {
        if (request.allowRegister() != null) client.setAllowRegister(request.allowRegister());
        if (request.allowLogin() != null) client.setAllowLogin(request.allowLogin());
        if (request.allowedRoles() != null) client.setAllowedRoles(clientMapper.joinRoles(request.allowedRoles()));
        if (request.roleRestrictionMode() != null) client.setRoleRestrictionMode(request.roleRestrictionMode());
        if (request.allowedAuthMethods() != null) {
            client.setAllowedAuthMethods(clientMapper.joinRoles(request.allowedAuthMethods()));
        }
        if (request.requireMfa() != null) client.setRequireMfa(request.requireMfa());
        if (request.captchaRequired() != null) client.setCaptchaRequired(request.captchaRequired());
        if (request.notifyNewDevice() != null) client.setNotifyNewDevice(request.notifyNewDevice());
        if (request.notifySuspiciousLogin() != null) client.setNotifySuspiciousLogin(request.notifySuspiciousLogin());
    }

    private static void applyNetworkChanges(OrganisationClient client, UpdateOrganisationClientRequest request) {
        if (request.ipAllowlist() != null) {
            client.setIpAllowlist(NetworkRules.ipRules(request.ipAllowlist(), "ipAllowlist"));
        }
        if (request.ipDenylist() != null) {
            client.setIpDenylist(NetworkRules.ipRules(request.ipDenylist(), "ipDenylist"));
        }
        if (request.allowedCountries() != null) {
            client.setAllowedCountries(NetworkRules.countries(request.allowedCountries(), "allowedCountries"));
        }
        if (request.deniedCountries() != null) {
            client.setDeniedCountries(NetworkRules.countries(request.deniedCountries(), "deniedCountries"));
        }
    }

    private String writeMetadata(Map<String, String> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(metadata);
        } catch (JacksonException e) {
            throw new BadRequestException("Invalid client settings");
        }
    }

    private static Long positiveOrNull(Long value) {
        return value > 0 ? value : null;
    }

    private static boolean requiresAuthentication(ClientType type, Boolean requested) {
        return switch (type) {
            case WEB -> false;
            case SERVER -> true;
            case ANDROID, IOS -> requested != null && requested;
        };
    }

    private static void rejectForcedTypeConflict(ClientType type, Boolean requested) {
        if (requested == null) {
            return;
        }
        if (type == ClientType.WEB && requested) {
            throw new BadRequestException("Web clients never require authentication");
        }
        if (type == ClientType.SERVER && !requested) {
            throw new BadRequestException("Server clients always require authentication");
        }
    }
}
