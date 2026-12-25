package com.nexxserve.nexxauth.service.organisation;

import com.nexxserve.nexxauth.entity.ClientService;
import com.nexxserve.nexxauth.entity.OrganisationClient;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * What changed on a client, for the audit log: {@code services: [USERS] -> [USERS, PAYMENTS]},
 * and for lists only the entries added and removed ({@code ipAllowlist: +10.0.0.0/8 -1.2.3.4}).
 */
final class ClientAuditTrail {

    /** Settings that widen or narrow who can reach the organisation; changing one is a security event. */
    private static final Set<String> SECURITY_SETTINGS = Set.of("enabled", "requireAuthentication", "services",
            "allowedRoles", "roleRestrictionMode", "allowedAuthMethods", "requireMfa", "captchaRequired",
            "ipAllowlist", "ipDenylist", "allowedCountries", "deniedCountries");
    private static final Set<String> LISTS = Set.of("allowedRoles", "allowedAuthMethods",
            "ipAllowlist", "ipDenylist", "allowedCountries", "deniedCountries");

    private ClientAuditTrail() {
    }

    /** The audited settings of {@code client} as they are now. */
    static Map<String, Object> snapshot(OrganisationClient client) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("name", client.getName());
        values.put("enabled", client.isEnabled());
        values.put("requireAuthentication", client.isRequireAuthentication());
        values.put("services", client.getServices() == null || client.getServices().isEmpty()
                ? EnumSet.noneOf(ClientService.class) : EnumSet.copyOf(client.getServices()));
        values.put("allowLogin", client.isAllowLogin());
        values.put("allowRegister", client.isAllowRegister());
        values.put("allowedRoles", client.getAllowedRoles());
        values.put("roleRestrictionMode", client.getRoleRestrictionMode());
        values.put("allowedAuthMethods", client.getAllowedAuthMethods());
        values.put("requireMfa", client.isRequireMfa());
        values.put("captchaRequired", client.isCaptchaRequired());
        values.put("ipAllowlist", client.getIpAllowlist());
        values.put("ipDenylist", client.getIpDenylist());
        values.put("allowedCountries", client.getAllowedCountries());
        values.put("deniedCountries", client.getDeniedCountries());
        values.put("accessTokenTtlSeconds", client.getAccessTokenTtlSeconds());
        values.put("refreshTokenTtlSeconds", client.getRefreshTokenTtlSeconds());
        values.put("maxSessionsPerUser", client.getMaxSessionsPerUser());
        values.put("notifyNewDevice", client.isNotifyNewDevice());
        values.put("notifySuspiciousLogin", client.isNotifySuspiciousLogin());
        values.put("settings", client.getSettings());
        return values;
    }

    /** One line per changed setting, joined with {@code "; "}; empty when nothing changed. */
    static String changes(Map<String, Object> before, Map<String, Object> after) {
        List<String> lines = new ArrayList<>();
        for (Map.Entry<String, Object> entry : after.entrySet()) {
            String key = entry.getKey();
            Object old = before.get(key);
            if (Objects.equals(old, entry.getValue())) {
                continue;
            }
            if ("settings".equals(key)) {
                lines.add("settings changed");
            } else {
                lines.add(LISTS.contains(key) ? listChange(key, old, entry.getValue())
                        : key + ": " + old + " -> " + entry.getValue());
            }
        }
        return String.join("; ", lines);
    }

    /** Whether any of the changed settings controls access. */
    static boolean touchesSecurity(Map<String, Object> before, Map<String, Object> after) {
        return SECURITY_SETTINGS.stream().anyMatch(key -> !Objects.equals(before.get(key), after.get(key)));
    }

    private static String listChange(String key, Object before, Object after) {
        Set<String> old = entries(before);
        Set<String> now = entries(after);
        StringBuilder line = new StringBuilder(key).append(':');
        now.stream().filter(entry -> !old.contains(entry)).forEach(entry -> line.append(" +").append(entry));
        old.stream().filter(entry -> !now.contains(entry)).forEach(entry -> line.append(" -").append(entry));
        return line.toString();
    }

    /** Entries of a stored list; split on commas only, since role names may hold spaces. */
    private static Set<String> entries(Object list) {
        Set<String> entries = new LinkedHashSet<>();
        if (list != null) {
            Arrays.stream(list.toString().split("[,\\r\\n]+")).map(String::trim)
                    .filter(entry -> !entry.isEmpty()).forEach(entries::add);
        }
        return entries;
    }
}
