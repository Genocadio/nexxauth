package com.nexxserve.nexxauth.service;

import com.nexxserve.nexxauth.entity.OrganisationClient;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.OrganisationUserKnownDevice;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.repository.OrganisationUserKnownDeviceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

@Service
public class AuthRiskService {
    private static final Logger log = LoggerFactory.getLogger(AuthRiskService.class);
    private final OrganisationUserKnownDeviceRepository knownDeviceRepository;

    public AuthRiskService(OrganisationUserKnownDeviceRepository knownDeviceRepository) {
        this.knownDeviceRepository = knownDeviceRepository;
    }

    public void enforceClientNetworkPolicy(OrganisationClient client, String ipAddress, String countryCode) {
        if (client == null) return;
        if (ipAddress != null && !ipAddress.isBlank()) {
            if (matchesAny(ipAddress, client.getIpDenylist())) {
                throw new BadRequestException("Authentication is not allowed from this IP address");
            }
            if (!isBlank(client.getIpAllowlist()) && !matchesAny(ipAddress, client.getIpAllowlist())) {
                throw new BadRequestException("Authentication is not allowed from this IP address");
            }
        }
        String cc = normalizeCountry(countryCode);
        if (cc != null) {
            Set<String> denied = csvSet(client.getDeniedCountries());
            if (denied.contains(cc)) {
                throw new BadRequestException("Authentication is not allowed from this country");
            }
            Set<String> allowed = csvSet(client.getAllowedCountries());
            if (!allowed.isEmpty() && !allowed.contains(cc)) {
                throw new BadRequestException("Authentication is not allowed from this country");
            }
        }
    }

    public void enforceAllowedAuthMethod(OrganisationClient client, OrganisationUser user, String methodName) {
        if (methodName == null) return;
        String normalized = methodName.trim().toUpperCase(Locale.ROOT);
        if (client != null) {
            Set<String> allowed = csvSet(client.getAllowedAuthMethods());
            if (!allowed.isEmpty() && !allowed.contains(normalized)) {
                throw new BadRequestException("This authentication method is not allowed for this client");
            }
        }
        if (user != null && user.getRoles() != null) {
            for (var role : user.getRoles()) {
                Set<String> allowed = csvSet(role.getAllowedAuthMethods());
                if (!allowed.isEmpty() && !allowed.contains(normalized)) {
                    throw new BadRequestException("This authentication method is not allowed for your role");
                }
            }
        }
    }

    public boolean isMfaRequired(OrganisationClient client, OrganisationUser user) {
        if (client != null && client.isRequireMfa()) return true;
        if (user != null && user.getRoles() != null) {
            for (var role : user.getRoles()) {
                if (role.isRequireMfa()) return true;
            }
        }
        return false;
    }

    /** Returns true if this device was seen before. */
    @Transactional
    public boolean recordDeviceAndCheckNew(OrganisationUser user, String ipAddress, String userAgent, String hostname, String countryCode) {
        if (user == null || user.getId() == null) return false;
        String fingerprint = fingerprint(ipAddress, userAgent);
        if (fingerprint == null) return false;
        Optional<OrganisationUserKnownDevice> existing = knownDeviceRepository.findByUserIdAndDeviceFingerprint(user.getId(), fingerprint);
        Instant now = Instant.now();
        if (existing.isPresent()) {
            OrganisationUserKnownDevice d = existing.get();
            d.setLastSeenAt(now);
            d.setSeenCount(d.getSeenCount() + 1);
            if (ipAddress != null) d.setIpAddress(ipAddress);
            if (userAgent != null) d.setUserAgent(truncate(userAgent, 2000));
            if (hostname != null) d.setHostname(truncate(hostname, 255));
            String cc = normalizeCountry(countryCode);
            if (cc != null) d.setCountryCode(cc);
            knownDeviceRepository.save(d);
            return false;
        }
        OrganisationUserKnownDevice d = new OrganisationUserKnownDevice();
        d.setUser(user);
        d.setDeviceFingerprint(fingerprint);
        d.setIpAddress(ipAddress);
        d.setUserAgent(truncate(userAgent, 2000));
        d.setHostname(truncate(hostname, 255));
        d.setCountryCode(normalizeCountry(countryCode));
        d.setFirstSeenAt(now);
        d.setLastSeenAt(now);
        d.setSeenCount(1);
        knownDeviceRepository.save(d);
        return true;
    }

    public String fingerprint(String ipAddress, String userAgent) {
        if ((ipAddress == null || ipAddress.isBlank()) && (userAgent == null || userAgent.isBlank())) return null;
        String raw = (ipAddress == null ? "" : ipAddress.trim()) + "|" + (userAgent == null ? "" : userAgent.trim());
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            return Integer.toHexString(raw.hashCode());
        }
    }

    private boolean matchesAny(String ip, String list) {
        for (String token : csvTokens(list)) {
            if (matchesIp(ip, token)) return true;
        }
        return false;
    }

    private boolean matchesIp(String ip, String rule) {
        try {
            if (!rule.contains("/")) {
                return InetAddress.getByName(ip).getHostAddress().equals(InetAddress.getByName(rule).getHostAddress());
            }
            String[] parts = rule.split("/", 2);
            InetAddress addr = InetAddress.getByName(ip);
            InetAddress net = InetAddress.getByName(parts[0].trim());
            int prefix = Integer.parseInt(parts[1].trim());
            byte[] a = addr.getAddress();
            byte[] n = net.getAddress();
            if (a.length != n.length) return false;
            int fullBytes = prefix / 8;
            int remBits = prefix % 8;
            for (int i = 0; i < fullBytes; i++) if (a[i] != n[i]) return false;
            if (remBits > 0) {
                int mask = (0xFF << (8 - remBits)) & 0xFF;
                if ((a[fullBytes] & mask) != (n[fullBytes] & mask)) return false;
            }
            return true;
        } catch (Exception e) {
            log.debug("IP rule parse failed for '{}': {}", rule, e.toString());
            return false;
        }
    }

    private List<String> csvTokens(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        String[] parts = raw.split("[,\\n\\r\\s]+");
        List<String> out = new ArrayList<>();
        for (String p : parts) { String t = p.trim(); if (!t.isEmpty()) out.add(t); }
        return out;
    }

    private Set<String> csvSet(String raw) {
        Set<String> out = new LinkedHashSet<>();
        for (String t : csvTokens(raw)) out.add(t.toUpperCase(Locale.ROOT));
        return out;
    }

    private static boolean isBlank(String v) { return v == null || v.isBlank(); }
    private static String normalizeCountry(String c) {
        if (c == null) return null;
        String t = c.trim().toUpperCase(Locale.ROOT);
        return t.isEmpty() ? null : t;
    }
    private static String truncate(String v, int max) { return v == null || v.length() <= max ? v : v.substring(0, max); }
}
