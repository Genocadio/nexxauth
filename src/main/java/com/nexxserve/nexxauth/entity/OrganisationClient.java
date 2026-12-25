package com.nexxserve.nexxauth.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.util.EnumSet;
import java.util.Set;

/**
 * An external app talking to an organisation's API. Identified on requests via
 * an opaque, non-guessable {@link #getClientKey()} sent as the {@code X-Client-Id}
 * header; auth-required clients additionally present
 * {@code Authorization: Bearer <static token>} (stored only as a SHA-256 hash).
 * See {@link ClientType} for the per-type access rules.
 */
@Getter
@Setter
@Entity
@Table(name = "organisation_clients")
public class OrganisationClient extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organisation_id", nullable = false)
    private Organisation organisation;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    /** Opaque, non-guessable identifier apps send as {@code X-Client-Id}. */
    @Column(name = "client_key", length = 64)
    private String clientKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "client_type", nullable = false, length = 20)
    private ClientType type;

    @Column(name = "require_authentication", nullable = false)
    private boolean requireAuthentication;

    /** SHA-256 hex of the client's static token; never the token itself. */
    @Column(name = "token_hash", length = 64)
    private String tokenHash;

    /** Organisation APIs this client may call with its token; see {@link ClientService}. */
    @Convert(converter = ClientServicesConverter.class)
    @Column(name = "services", nullable = false, length = 200)
    private Set<ClientService> services = EnumSet.noneOf(ClientService.class);

    @Column(name = "enabled", nullable = false)
    private boolean enabled = true;

    /** Free-form JSON settings (may be blank). */
    @Column(name = "settings", length = 4000)
    private String settings;

    // --- per-client login/register restrictions ---

    /** When false, registration via this client is blocked. */
    @Column(name = "allow_register", nullable = false)
    private boolean allowRegister = true;

    /** When false, login via this client is blocked. */
    @Column(name = "allow_login", nullable = false)
    private boolean allowLogin = true;

    /** Comma-separated role names; the interpretation depends on
     * {@link #roleRestrictionMode}: ALLOWLIST = only these roles may login,
     * BLOCKLIST = these roles are prohibited, NONE = no restriction. */
    @Column(name = "allowed_roles", length = 500)
    private String allowedRoles;

    /** How {@link #allowedRoles} is interpreted. Defaults to NONE (no
     * restriction) for backward compatibility. */
    @Enumerated(EnumType.STRING)
    @Column(name = "role_restriction_mode", nullable = false, length = 20)
    private RoleRestrictionMode roleRestrictionMode = RoleRestrictionMode.NONE;

    // --- session overrides (null = use organisation defaults) ---

    /** Override for access-token lifetime (seconds). Null falls back to org default. */
    @Column(name = "access_token_ttl_seconds")
    private Long accessTokenTtlSeconds;

    /** Override for refresh-token lifetime (seconds). Null falls back to org default. */
    @Column(name = "refresh_token_ttl_seconds")
    private Long refreshTokenTtlSeconds;

    /** Override for concurrent sessions per user. Null falls back to org default. */
    @Column(name = "max_sessions_per_user")
    private Integer maxSessionsPerUser;

    // --- auth method / MFA policy ---

    /** Comma-separated auth methods allowed for this client (e.g. PASSWORD,OTP).
     * Null/blank means all org-enabled methods are allowed. */
    @Column(name = "allowed_auth_methods", length = 200)
    private String allowedAuthMethods;

    /** When true, users authenticating via this client must satisfy MFA/2FA. */
    @Column(name = "require_mfa", nullable = false)
    private boolean requireMfa = false;

    // --- adaptive / risk controls ---

    /** Comma/newline-separated IPs or CIDRs allowed to authenticate via this client. */
    @Column(name = "ip_allowlist", columnDefinition = "TEXT")
    private String ipAllowlist;

    /** Comma/newline-separated IPs or CIDRs denied for this client. */
    @Column(name = "ip_denylist", columnDefinition = "TEXT")
    private String ipDenylist;

    /** Comma-separated ISO country codes allowed (requires trusted country header). */
    @Column(name = "allowed_countries", length = 500)
    private String allowedCountries;

    /** Comma-separated ISO country codes denied. */
    @Column(name = "denied_countries", length = 500)
    private String deniedCountries;

    /** When true, public auth endpoints require a valid CAPTCHA token. */
    @Column(name = "captcha_required", nullable = false)
    private boolean captchaRequired = false;

    /** Notify user (via nexxnotify/webhook) when a login comes from a new device. */
    @Column(name = "notify_new_device", nullable = false)
    private boolean notifyNewDevice = false;

    /** Notify on suspicious login signals (new device/country/blocked attempt). */
    @Column(name = "notify_suspicious_login", nullable = false)
    private boolean notifySuspiciousLogin = false;
}
