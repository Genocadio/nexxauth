package com.nexxserve.nexxauth.service.organisation;

import com.nexxserve.nexxauth.dto.response.OrganisationSessionSummaryResponse;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Page;
import com.nexxserve.nexxauth.dto.response.PageResponse;
import java.util.HashMap;
import com.nexxserve.nexxauth.service.webhook.WebhookOutbox;
import com.nexxserve.nexxauth.dto.response.OrganisationSessionResponse;
import com.nexxserve.nexxauth.dto.response.SessionTimelineEvent;
import com.nexxserve.nexxauth.entity.OrganisationClient;
import com.nexxserve.nexxauth.entity.OrganisationRefreshToken;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.exception.ResourceNotFoundException;
import com.nexxserve.nexxauth.repository.OrganisationClientRepository;
import com.nexxserve.nexxauth.repository.OrganisationRefreshTokenRepository;
import com.nexxserve.nexxauth.repository.OrganisationUserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Manages sessions for organisation users. A "session" is a group of refresh
 * tokens sharing the same {@code sessionId} UUID — the original login's
 * IP + user-agent. On token rotation the session id is carried forward so the
 * session remains trackable. Same-IP re-login reuses the existing session
 * instead of creating a duplicate.
 */
@Service
public class OrganisationSessionService {

    /** The {@code clientKey} filter value for sessions opened without a client. */
    static final String NO_CLIENT = "__none__";

    private final OrganisationRefreshTokenRepository refreshTokenRepository;
    private final OrganisationUserRepository userRepository;
    private final OrganisationClientRepository clientRepository;
    private final WebhookOutbox authWebhookEmitter;

    public OrganisationSessionService(OrganisationRefreshTokenRepository refreshTokenRepository,
                                       OrganisationUserRepository userRepository,
                                       OrganisationClientRepository clientRepository,
                                       WebhookOutbox authWebhookEmitter) {
        this.refreshTokenRepository = refreshTokenRepository;
        this.userRepository = userRepository;
        this.clientRepository = clientRepository;
        this.authWebhookEmitter = authWebhookEmitter;
    }

    /**
     * Generate a new session UUID for a fresh login.
     */
    public String newSessionId() {
        return UUID.randomUUID().toString();
    }

    /**
     * Check if the user already has an active session with the same IP and
     * user-agent. If so, return the existing session id so the new token joins
     * that session (re-login behaviour). Otherwise return {@code null}.
     */
    @Transactional(readOnly = true)
    public String findExistingSessionId(Long userId, String ipAddress, String userAgent) {
        if (ipAddress == null || userAgent == null) return null;
        List<OrganisationRefreshToken> existing =
                refreshTokenRepository.findActiveByUserAndIpAndAgent(userId, ipAddress, userAgent, Instant.now());
        return existing.isEmpty() ? null : existing.getFirst().getSessionId();
    }

    /**
     * A page of an organisation's sessions, optionally narrowed to one user
     * and/or client ({@code null} skips a filter; {@code clientKey="__none__"}
     * matches sessions opened without a client). Active sessions come first,
     * then the most recently opened or refreshed.
     */
    @Transactional(readOnly = true)
    public PageResponse<OrganisationSessionResponse> listSessions(Long organisationId, Long userId, String clientKey,
                                                                  int page, int size) {
        boolean withoutClient = NO_CLIENT.equals(clientKey);
        Page<String> ids = refreshTokenRepository.findSessionIds(organisationId, userId,
                withoutClient ? null : clientKey, withoutClient, Instant.now(),
                PageResponse.request(page, size, Sort.unsorted()));
        Map<String, OrganisationSessionResponse> byId = new HashMap<>();
        if (!ids.isEmpty()) {
            List<OrganisationRefreshToken> tokens = refreshTokenRepository.findBySessionIds(organisationId,
                    ids.getContent());
            aggregateSessions(tokens, clientInfo(organisationId, tokens))
                    .forEach(session -> byId.put(session.sessionId(), session));
        }
        return PageResponse.of(ids.map(byId::get));
    }

    /** How many sessions {@link #listSessions} would list, how many are active, and for how many users. */
    @Transactional(readOnly = true)
    public OrganisationSessionSummaryResponse summarise(Long organisationId, Long userId, String clientKey) {
        boolean withoutClient = NO_CLIENT.equals(clientKey);
        Object[] counts = refreshTokenRepository.countSessions(organisationId, userId,
                withoutClient ? null : clientKey, withoutClient, Instant.now()).getFirst();
        return new OrganisationSessionSummaryResponse(((Number) counts[0]).longValue(),
                ((Number) counts[1]).longValue(), ((Number) counts[2]).longValue());
    }

    /** Names and types of the clients these tokens were issued through. */
    private Map<String, ClientInfo> clientInfo(Long organisationId, List<OrganisationRefreshToken> tokens) {
        List<String> clientKeys = tokens.stream()
                .map(OrganisationRefreshToken::getClientKey)
                .filter(k -> k != null && !k.isBlank())
                .distinct()
                .toList();
        Map<String, ClientInfo> clientInfoMap = new HashMap<>();
        if (!clientKeys.isEmpty()) {
            for (OrganisationClient client : clientRepository.findByOrganisationIdAndClientKeyIn(organisationId,
                    clientKeys)) {
                clientInfoMap.put(client.getClientKey(),
                        new ClientInfo(client.getName(), client.getType() != null ? client.getType().name() : null));
            }
        }
        return clientInfoMap;
    }

    /**
     * Revoke a single session (all its tokens) and return the session id
     * that was revoked, or throw if not found.
     */
    @Transactional
    public String revokeSession(Long organisationId, String sessionId) {
        // Verify the session belongs to this organisation
        List<OrganisationRefreshToken> tokens = refreshTokenRepository.findBySessionId(sessionId);
        boolean belongsToOrg = tokens.stream()
                .anyMatch(t -> t.getOrganisationUser().getOrganisation().getId().equals(organisationId));
        if (!belongsToOrg) {
            throw ResourceNotFoundException.of("Session", sessionId);
        }

        Instant now = Instant.now();
        // Org-scoped update: a (theoretical) session-id collision must not revoke
        // another organisation's tokens.
        refreshTokenRepository.revokeBySessionIdAndOrganisationId(sessionId, organisationId, now);
        tokens.stream()
                .map(OrganisationRefreshToken::getOrganisationUser)
                .filter(Objects::nonNull)
                .findFirst()
                .ifPresent(user -> authWebhookEmitter.userSessionRevoked(user, "SESSION_REVOKED"));
        return sessionId;
    }

    /**
     * Get the token-rotation timeline for a single session. Returns all tokens
     * (including revoked/expired) ordered by creation time, so the UI can draw
     * a chronological activity strip. With {@code ownerOnly}, a session of
     * anyone else is reported as not found.
     */
    @Transactional(readOnly = true)
    public List<SessionTimelineEvent> sessionTimeline(Long organisationId, String sessionId, Long ownerOnly) {
        List<OrganisationRefreshToken> tokens = refreshTokenRepository.findBySessionIdOrderByCreatedAtAsc(sessionId);
        if (tokens.isEmpty()) {
            throw ResourceNotFoundException.of("Session", sessionId);
        }
        // Verify the session belongs to this organisation
        boolean belongsToOrg = tokens.stream()
                .anyMatch(t -> t.getOrganisationUser().getOrganisation().getId().equals(organisationId));
        // ...and, for a caller who may only see their own, to them (else it does not exist for them)
        boolean visible = ownerOnly == null || tokens.stream()
                .allMatch(t -> t.getOrganisationUser().getId().equals(ownerOnly));
        if (!belongsToOrg || !visible) {
            throw ResourceNotFoundException.of("Session", sessionId);
        }
        return tokens.stream()
                .map(t -> new SessionTimelineEvent(
                        t.getCreatedAt(),
                        t.getExpiresAt(),
                        t.getRevokedAt(),
                        t.getEvictedAt(),
                        !t.isRevoked() && !t.isEvicted() && !t.isExpired(),
                        t.getClientKey(),
                        t.getHostname()
                ))
                .toList();
    }

    /**
     * Revoke all sessions for a user within an organisation.
     */
    @Transactional
    public int revokeAllUserSessions(Long organisationId, Long userId) {
        // Verify user belongs to this org
        OrganisationUser user = userRepository.findById(userId)
                .filter(u -> u.getOrganisation().getId().equals(organisationId))
                .orElseThrow(() -> ResourceNotFoundException.of("OrganisationUser", userId));

        Instant now = Instant.now();
        List<OrganisationRefreshToken> active =
                refreshTokenRepository.findActiveByUserIdOrderByExpiresAtAsc(userId, now);
        // One bulk update per distinct session, and the returned count is the
        // number of sessions revoked (not the number of tokens).
        Set<String> sessionIds = new LinkedHashSet<>();
        for (OrganisationRefreshToken token : active) {
            if (token.getSessionId() != null) {
                sessionIds.add(token.getSessionId());
            }
        }
        for (String sid : sessionIds) {
            refreshTokenRepository.revokeBySessionIdAndUserId(sid, userId, now);
        }
        if (!sessionIds.isEmpty()) {
            authWebhookEmitter.userSessionRevoked(user, "ALL_SESSIONS_REVOKED");
        }
        return sessionIds.size();
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    /**
     * Aggregate a flat list of tokens into sessions grouped by sessionId.
     */
    private List<OrganisationSessionResponse> aggregateSessions(List<OrganisationRefreshToken> tokens,
                                                                   Map<String, ClientInfo> clientInfoMap) {
        Instant now = Instant.now();
        // Group by sessionId, preserving insertion order
        Map<String, List<OrganisationRefreshToken>> grouped = new LinkedHashMap<>();
        for (OrganisationRefreshToken token : tokens) {
            String sid = token.getSessionId();
            if (sid == null) continue; // legacy tokens without session id
            grouped.computeIfAbsent(sid, k -> new ArrayList<>()).add(token);
        }

        List<OrganisationSessionResponse> sessions = new ArrayList<>();
        for (Map.Entry<String, List<OrganisationRefreshToken>> entry : grouped.entrySet()) {
            List<OrganisationRefreshToken> sessionTokens = entry.getValue();
            // Use the first token (most recent) for metadata
            OrganisationRefreshToken primary = sessionTokens.getFirst();
            OrganisationUser user = primary.getOrganisationUser();

            Instant earliest = sessionTokens.stream()
                    .map(OrganisationRefreshToken::getCreatedAt)
                    .min(Instant::compareTo)
                    .orElse(primary.getCreatedAt());

            Instant latestActivity = sessionTokens.stream()
                    .flatMap(t -> Stream.of(t.getCreatedAt(), t.getRevokedAt(), t.getEvictedAt()))
                    .filter(Objects::nonNull)
                    .max(Instant::compareTo)
                    .orElse(primary.getCreatedAt());

            Instant latestExpiry = sessionTokens.stream()
                    .map(OrganisationRefreshToken::getExpiresAt)
                    .max(Instant::compareTo)
                    .orElse(primary.getExpiresAt());

            boolean anyActive = sessionTokens.stream()
                    .anyMatch(t -> !t.isRevoked() && !t.isEvicted() && !t.isExpired());

            String identifier = user.getUsername() != null ? user.getUsername()
                    : user.getPrimaryEmail() != null ? user.getPrimaryEmail()
                    : user.getPrimaryPhone() != null ? user.getPrimaryPhone() : "unknown";

            // Use the client key from the most recent token in the session
            String clientKey = sessionTokens.stream()
                    .map(OrganisationRefreshToken::getClientKey)
                    .filter(k -> k != null && !k.isBlank())
                    .findFirst()
                    .orElse(null);
            // Source hostname from the most recent token in the session
            String hostname = sessionTokens.stream()
                    .map(OrganisationRefreshToken::getHostname)
                    .filter(h -> h != null && !h.isBlank())
                    .findFirst()
                    .orElse(null);
            ClientInfo info = clientKey != null ? clientInfoMap.get(clientKey) : null;

            sessions.add(new OrganisationSessionResponse(
                    entry.getKey(),
                    user.getId(),
                    identifier,
                    primary.getIpAddress(),
                    primary.getUserAgent(),
                    clientKey,
                    info != null ? info.name() : (clientKey != null ? clientKey : null),
                    info != null ? info.type() : null,
                    hostname,
                    earliest,
                    latestActivity,
                    latestExpiry,
                    anyActive,
                    sessionTokens.size()
            ));
        }

        // Sort: active sessions first, then by last activity descending
        sessions.sort((a, b) -> {
            if (a.active() != b.active()) return a.active() ? -1 : 1;
            return b.lastActivityAt().compareTo(a.lastActivityAt());
        });

        return sessions;
    }

    private record ClientInfo(String name, String type) {
    }
}
