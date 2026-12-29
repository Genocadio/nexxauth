package com.nexxserve.nexxauth.service.audit;

import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.Platform;
import com.nexxserve.nexxauth.security.SecurityAlerts;
import com.nexxserve.nexxauth.security.UnauthenticatedLogThrottle;
import com.nexxserve.nexxauth.util.ClientIps;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Security-relevant audit events (login success/failure, registrations, token
 * rotation, key rotation, session revocations). Written to the dedicated
 * {@code AUDIT} logger at INFO: in production the ECS structured logging turns
 * every line into one JSON document, and the {@code requestId} (from
 * {@code RequestIdFilter}'s MDC) correlates the event with the full request
 * trail. Events are also designed to be greppable in dev:
 *
 * <pre>
 *   AUDIT event=ORG_LOGIN_SUCCESS actor=jane org=oa-org ip=127.0.0.1
 * </pre>
 *
 * This is a log-based trail on purpose: it never touches the request/response
 * path, can never fail the caller, and the format can be shipped to any log
 * aggregator. For a queryable audit store, persist these events to a table
 * instead of / in addition to logging.
 */
@Component
public class AuthAuditService {

    public static final String LOGGER_NAME = "AUDIT";

    private static final Logger AUDIT = LoggerFactory.getLogger(LOGGER_NAME);

    private final LogService logService;
    private final UnauthenticatedLogThrottle logThrottle;
    private final SecurityAlerts alerts;

    public AuthAuditService(LogService logService, UnauthenticatedLogThrottle logThrottle, SecurityAlerts alerts) {
        this.logService = logService;
        this.logThrottle = logThrottle;
        this.alerts = alerts;
    }

    /** Platform auth events. */
    public static final String PLATFORM_REGISTER = "PLATFORM_REGISTER";
    public static final String PLATFORM_LOGIN_SUCCESS = "PLATFORM_LOGIN_SUCCESS";
    public static final String PLATFORM_LOGIN_FAILURE = "PLATFORM_LOGIN_FAILURE";
    public static final String PLATFORM_REFRESH = "PLATFORM_REFRESH";
    public static final String PLATFORM_SIGN_IN_CODE_CONFIRMED = "PLATFORM_SIGN_IN_CODE_CONFIRMED";
    public static final String PLATFORM_TWO_FACTOR_ENABLED = "PLATFORM_TWO_FACTOR_ENABLED";
    public static final String PLATFORM_TWO_FACTOR_DISABLED = "PLATFORM_TWO_FACTOR_DISABLED";
    public static final String PLATFORM_AUTHENTICATOR_ADDED = "PLATFORM_AUTHENTICATOR_ADDED";
    public static final String PLATFORM_AUTHENTICATOR_REMOVED = "PLATFORM_AUTHENTICATOR_REMOVED";
    public static final String PLATFORM_AUTHENTICATOR_CONFIRMED = "PLATFORM_AUTHENTICATOR_CONFIRMED";
    public static final String PLATFORM_AUTHENTICATOR_FAILED = "PLATFORM_AUTHENTICATOR_FAILED";
    public static final String PLATFORM_RECOVERY_CODE_USED = "PLATFORM_RECOVERY_CODE_USED";
    public static final String PLATFORM_RECOVERY_CODES_REPLACED = "PLATFORM_RECOVERY_CODES_REPLACED";
    /** A console session was refreshed from another IP than its last one. */
    public static final String PLATFORM_REFRESH_IP_CHANGED = "PLATFORM_REFRESH_IP_CHANGED";
    public static final String PLATFORM_LOGOUT = "PLATFORM_LOGOUT";
    public static final String PLATFORM_PASSWORD_CHANGED = "PLATFORM_PASSWORD_CHANGED";
    public static final String PLATFORM_TOKEN_REUSE = "PLATFORM_TOKEN_REUSE";
    public static final String PLATFORM_DISABLED = "PLATFORM_DISABLED";
    public static final String PLATFORM_EMAIL_VERIFIED = "PLATFORM_EMAIL_VERIFIED";
    public static final String PLATFORM_PASSWORD_RESET_REQUESTED = "PLATFORM_PASSWORD_RESET_REQUESTED";
    public static final String PLATFORM_PASSWORD_RESET = "PLATFORM_PASSWORD_RESET";

    /** System owner events. */
    public static final String SYSTEM_OWNER_SIGN_IN = "SYSTEM_OWNER_SIGN_IN";
    public static final String SYSTEM_OWNER_SIGN_IN_FAILURE = "SYSTEM_OWNER_SIGN_IN_FAILURE";
    public static final String SYSTEM_OWNER_SETUP = "SYSTEM_OWNER_SETUP";
    public static final String SYSTEM_OWNER_PASSWORD_RESET = "SYSTEM_OWNER_PASSWORD_RESET";
    public static final String SYSTEM_OWNER_PASSWORD_CHANGED = "SYSTEM_OWNER_PASSWORD_CHANGED";
    public static final String SYSTEM_SERVICE_CHANGED = "SYSTEM_SERVICE_CHANGED";
    public static final String SYSTEM_SUPER_USER_TWO_STEP_CHANGED = "SYSTEM_SUPER_USER_TWO_STEP_CHANGED";
    public static final String SYSTEM_NOTIFY_CHANNEL_CHANGED = "SYSTEM_NOTIFY_CHANNEL_CHANGED";
    public static final String SYSTEM_PLATFORM_USER_CHANGED = "SYSTEM_PLATFORM_USER_CHANGED";
    public static final String SYSTEM_CLIENT_CHANGED = "SYSTEM_CLIENT_CHANGED";
    public static final String SYSTEM_KEY_ROTATED = "SYSTEM_KEY_ROTATED";
    public static final String SYSTEM_NEXXNOTIFY_CHANGED = "SYSTEM_NEXXNOTIFY_CHANGED";
    public static final String NOTIFY_CHANNEL_CHANGED = "NOTIFY_CHANNEL_CHANGED";

    /** Organisation auth events. */
    public static final String ORG_REGISTER = "ORG_REGISTER";
    public static final String ORG_REGISTER_FAILURE = "ORG_REGISTER_FAILURE";
    public static final String ORG_LOGIN_SUCCESS = "ORG_LOGIN_SUCCESS";
    public static final String ORG_LOGIN_FAILURE = "ORG_LOGIN_FAILURE";
    /** An address owner signed in by code on an account with an unconfirmed
     * password: sessions revoked, password removed. */
    public static final String ORG_ACCOUNT_CLAIMED = "ORG_ACCOUNT_CLAIMED";
    /** An account (org or platform) reached the failed-sign-in limit and is locked. */
    public static final String ACCOUNT_LOCKED = "ACCOUNT_LOCKED";
    public static final String ORG_KEY_REVOKED = "ORG_KEY_REVOKED";
    public static final String ORG_REFRESH = "ORG_REFRESH";
    public static final String ORG_LOGOUT = "ORG_LOGOUT";
    public static final String ORG_PASSWORD_CHANGED = "ORG_PASSWORD_CHANGED";
    public static final String ORG_KEY_ROTATED = "ORG_KEY_ROTATED";
    public static final String ORG_TOKEN_REUSE = "ORG_TOKEN_REUSE";

    /** Verification (OTP / magic link via nexxnotify) events. */
    public static final String ORG_VERIFICATION_SENT = "ORG_VERIFICATION_SENT";
    /** A requested code was entered from another IP than the one that asked for it. */
    public static final String ORG_CODE_IP_MISMATCH = "ORG_CODE_IP_MISMATCH";
    /** A requested code came back without its token, accepted during the switch-over (code-token LOG_ONLY). */
    public static final String ORG_CODE_TOKEN_MISSING = "ORG_CODE_TOKEN_MISSING";
    /** A session was refreshed from another IP than its last one. */
    public static final String ORG_REFRESH_IP_CHANGED = "ORG_REFRESH_IP_CHANGED";
    public static final String ORG_REFRESH_BLOCKED = "ORG_REFRESH_BLOCKED";
    public static final String WEBHOOK_ENDPOINT_ADDED = "WEBHOOK_ENDPOINT_ADDED";
    public static final String WEBHOOK_ENDPOINT_CHANGED = "WEBHOOK_ENDPOINT_CHANGED";
    public static final String WEBHOOK_ENDPOINT_REMOVED = "WEBHOOK_ENDPOINT_REMOVED";
    public static final String WEBHOOK_ENDPOINT_AUTO_DISABLED = "WEBHOOK_ENDPOINT_AUTO_DISABLED";
    public static final String ORG_TWO_FACTOR_ENABLED = "ORG_TWO_FACTOR_ENABLED";
    public static final String ORG_TWO_FACTOR_DISABLED = "ORG_TWO_FACTOR_DISABLED";
    public static final String ORG_IDENTIFIER_VERIFIED = "ORG_IDENTIFIER_VERIFIED";
    public static final String ORG_PASSWORD_RESET = "ORG_PASSWORD_RESET";
    public static final String ORG_PASSWORD_RESET_FAILURE = "ORG_PASSWORD_RESET_FAILURE";

    /** Organisation user-field configuration events. */
    public static final String ORG_USER_FIELD_CREATED = "ORG_USER_FIELD_CREATED";
    public static final String ORG_USER_FIELD_UPDATED = "ORG_USER_FIELD_UPDATED";
    public static final String ORG_USER_FIELD_DELETED = "ORG_USER_FIELD_DELETED";

    /** User management events (platform + org). */
    public static final String PLATFORM_USER_REMOVED = "PLATFORM_USER_REMOVED";
    public static final String PLATFORM_USER_ROLE_CHANGED = "PLATFORM_USER_ROLE_CHANGED";
    public static final String PLATFORM_CREATED = "PLATFORM_CREATED";
    public static final String PLATFORM_INVITATION_SENT = "PLATFORM_INVITATION_SENT";
    public static final String PLATFORM_INVITATION_REVOKED = "PLATFORM_INVITATION_REVOKED";
    public static final String PLATFORM_INVITATION_ACCEPTED = "PLATFORM_INVITATION_ACCEPTED";
    public static final String PLATFORM_INVITATION_DECLINED = "PLATFORM_INVITATION_DECLINED";

    /** NexxPay events. */
    public static final String PAYMENT_METHOD_CHANGED = "PAYMENT_METHOD_CHANGED";
    public static final String PAYMENT_CREDENTIALS_SET = "PAYMENT_CREDENTIALS_SET";
    public static final String PAYMENT_RATE_CHANGED = "PAYMENT_RATE_CHANGED";
    public static final String PAYMENT_CREDENTIALS_REMOVED = "PAYMENT_CREDENTIALS_REMOVED";
    public static final String PAYMENT_CREATED = "PAYMENT_CREATED";
    public static final String PAYMENT_REVIEWED = "PAYMENT_REVIEWED";
    public static final String PLATFORM_ACCOUNTS_PURGED = "PLATFORM_ACCOUNTS_PURGED";
    public static final String ORG_USER_CREATED = "ORG_USER_CREATED";
    public static final String ORG_USER_UPDATED = "ORG_USER_UPDATED";
    public static final String ORG_USER_DELETED = "ORG_USER_DELETED";
    public static final String ORG_USER_ENABLED = "ORG_USER_ENABLED";
    public static final String ORG_USER_DISABLED = "ORG_USER_DISABLED";
    public static final String ORG_USER_PASSWORD_RESET = "ORG_USER_PASSWORD_RESET";
    public static final String ORG_USER_ROLES_CHANGED = "ORG_USER_ROLES_CHANGED";
    public static final String ORG_USER_LOGIN_METHOD_CHANGED = "ORG_USER_LOGIN_METHOD_CHANGED";
    /** An administrator triggered a verification send for one of the user's addresses. */
    public static final String ORG_USER_VERIFICATION_SENT = "ORG_USER_VERIFICATION_SENT";
    /** An administrator triggered a password reset send so the user picks their own password. */
    public static final String ORG_USER_PASSWORD_RESET_SENT = "ORG_USER_PASSWORD_RESET_SENT";
    /** An administrator changed an address's verified state by hand, bypassing proof of ownership. */
    public static final String ORG_USER_ADDRESS_VERIFIED = "ORG_USER_ADDRESS_VERIFIED";
    public static final String ORG_USER_ADDRESS_UNVERIFIED = "ORG_USER_ADDRESS_UNVERIFIED";

    /** Organisation management events. */
    public static final String ORG_CREATED = "ORG_CREATED";
    public static final String ORG_UPDATED = "ORG_UPDATED";
    public static final String ORG_DELETED = "ORG_DELETED";

    /** Organisation role events. */
    public static final String ORG_ROLE_CREATED = "ORG_ROLE_CREATED";
    public static final String ORG_ROLE_UPDATED = "ORG_ROLE_UPDATED";
    public static final String ORG_ROLE_DELETED = "ORG_ROLE_DELETED";

    /** Organisation client events. */
    public static final String ORG_CLIENT_CREATED = "ORG_CLIENT_CREATED";
    public static final String ORG_CLIENT_UPDATED = "ORG_CLIENT_UPDATED";
    public static final String ORG_CLIENT_DELETED = "ORG_CLIENT_DELETED";
    public static final String ORG_CLIENT_TOKEN_ROTATED = "ORG_CLIENT_TOKEN_ROTATED";

    /** Organisation session events. */
    public static final String ORG_SESSION_REVOKED = "ORG_SESSION_REVOKED";
    public static final String ORG_SESSIONS_REVOKED_ALL = "ORG_SESSIONS_REVOKED_ALL";

    /** Risk / security events. */
    public static final String RATE_LIMIT_EXCEEDED = "RATE_LIMIT_EXCEEDED";
    public static final String CORS_ORIGIN_REJECTED = "CORS_ORIGIN_REJECTED";

    public void log(String event, String actor, String organisation) {
        log(event, actor, organisation, null);
    }

    public void log(String event, String actor, String organisation, String detail) {
        HttpServletRequest request = currentRequest();
        String ip = request != null
                ? ClientIps.resolve(request)
                : "-";
        AUDIT.info("AUDIT event={} actor={} organisation={} detail={} ip={}",
                event, sanitize(actor), organisation == null ? "-" : organisation,
                sanitize(detail) == null ? "-" : sanitize(detail), ip);
        alerts.onEvent(event, organisation, sanitize(detail));
    }

    /** A failed organisation sign-in (WARN, SECURITY), with the reason in {@code detail}. */
    public void orgLoginFailure(Organisation organisation, String identifier, String detail) {
        logPersisted(LogLevel.WARN, LogCategory.SECURITY, ORG_LOGIN_FAILURE, identifier,
                organisation.getSlug(), organisation.getId(), detail);
    }

    /**
     * Persist and broadcast a log entry to SSE clients, in addition to the
     * console log line above. Organisation-scoped events pass the org id;
     * platform-level events pass {@code null}.
     */
    public void logPersisted(LogLevel level, LogCategory category, String event, String actor,
                             String organisationSlug, Long organisationId, String detail) {
        persist(level, category, event, actor, organisationSlug, null, organisationId, detail);
    }

    /**
     * A platform-level event recorded against {@code platform} explicitly,
     * for requests whose path does not name it ({@code POST /platforms},
     * {@code /invitations/...}), so it still shows in that platform's logs.
     */
    public void logPlatform(LogLevel level, LogCategory category, String event, String actor,
                            Platform platform, String detail) {
        persist(level, category, event, actor, platform.getSlug(), platform.getId(), null, detail);
    }

    /** {@code slug} names the event's scope in the console line: the
     * organisation's, or the platform's for platform events. */
    private void persist(LogLevel level, LogCategory category, String event, String actor,
                         String slug, Long platformId, Long organisationId, String detail) {
        // Still emit the console line with the slug (tests assert on this format)
        HttpServletRequest request = currentRequest();
        String ip = request != null
                ? ClientIps.resolve(request)
                : "-";
        AUDIT.info("AUDIT event={} actor={} organisation={} detail={} ip={}",
                event, sanitize(actor), slug == null ? "-" : slug,
                sanitize(detail) == null ? "-" : sanitize(detail), ip);
        alerts.onEvent(event, slug, sanitize(detail));

        // Persist to the log_entries table and broadcast via SSE
        try {
            logService.logEvent(level, category, event, sanitize(event),
                    platformId, organisationId, sanitize(actor), sanitize(detail), null, null);
        } catch (Exception e) {
            // Never let logging break the caller
            AUDIT.warn("Failed to persist log entry: {}", e.getMessage());
        }
    }

    /**
     * Log a risk event from a servlet filter where the request context may
     * not be fully available. Accepts IP and domain explicitly.
     */
    public void logRisk(LogLevel level, String event, String ip, String domain, String detail) {
        AUDIT.warn("AUDIT event={} ip={} domain={} detail={}",
                event, ip == null ? "-" : ip,
                domain == null ? "-" : domain,
                sanitize(detail) == null ? "-" : sanitize(detail));
        alerts.onEvent(event, null, sanitize(detail));
        // Risk events come from anonymous traffic (CORS probes): persist a
        // bounded sample, the application log above keeps every one.
        if (!logThrottle.allow(event)) {
            return;
        }
        try {
            logService.logEvent(level, LogCategory.SECURITY, event, sanitize(event),
                    null, null, "system", sanitize(detail), null, domain);
        } catch (Exception e) {
            AUDIT.warn("Failed to persist risk log entry: {}", e.getMessage());
        }
    }

    /** Strips control characters from attacker-controllable values (login
     * identifiers echoed into audit lines), so no input can forge or break a
     * log line even in plain-console dev output. */
    private String sanitize(String value) {
        if (value == null) {
            return null;
        }
        StringBuilder cleaned = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || (c >= 0x7f && c < 0xa0)) {
                continue;
            }
            cleaned.append(c);
        }
        return cleaned.toString();
    }

    private HttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            return attributes.getRequest();
        }
        return null;
    }
}
