package com.nexxserve.nexxauth.service.orgauth;

import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.organisation.OrganisationSessionSettingsService;
import com.nexxserve.nexxauth.service.token.AbstractRefreshTokenService;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationClient;
import com.nexxserve.nexxauth.entity.OrganisationRefreshToken;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.repository.OrganisationClientRepository;
import com.nexxserve.nexxauth.repository.OrganisationRefreshTokenRepository;
import com.nexxserve.nexxauth.security.jwt.JwtProperties;
import com.nexxserve.nexxauth.util.RefreshTokens;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Issues, rotates and revokes opaque refresh tokens for organisation users
 * (same security model as {@link RefreshTokenService}: hashed storage, rotation
 * on every refresh, token-family revocation on detected reuse). Also enforces
 * the organisation's concurrent-session limit: when a user exceeds the allowed
 * number of live sessions the oldest session is evicted.
 */
@Service
public class OrganisationRefreshTokenService
        extends AbstractRefreshTokenService<OrganisationUser, OrganisationRefreshToken> {

    private final OrganisationRefreshTokenRepository refreshTokenRepository;
    private final OrganisationClientRepository clientRepository;
    private final OrganisationSessionSettingsService sessionSettingsService;
    private final EntityManager entityManager;
    private final AuthAuditService audit;

    public OrganisationRefreshTokenService(OrganisationRefreshTokenRepository refreshTokenRepository,
                                           OrganisationClientRepository clientRepository,
                                           JwtProperties jwtProperties, PlatformTransactionManager transactionManager,
                                           OrganisationSessionSettingsService sessionSettingsService,
                                           EntityManager entityManager,
                                           AuthAuditService audit) {
        super(jwtProperties, transactionManager);
        this.refreshTokenRepository = refreshTokenRepository;
        this.clientRepository = clientRepository;
        this.sessionSettingsService = sessionSettingsService;
        this.entityManager = entityManager;
        this.audit = audit;
    }

    /**
     * Ensures the user stays within the org's concurrent-session limit. Call
     * before issuing a new session: if the user is at (or over) the limit, the
     * oldest live sessions are evicted so the new one fits. A session limit of
     * 1 makes every new login sign out all previous sessions. Eviction marks
     * the token {@code evictedAt} (not {@code revokedAt}): the evicted session
     * dies quietly and cannot trigger the family-wide theft detection.
     */
    @Transactional
    public void enforceSessionLimit(Organisation organisation, Long userId, OrganisationClient client,
                                    OrganisationUser user) {
        // Lock ONLY the user row — not the organisation row. Two different users
        // logging in concurrently under the same org share zero data (each user's
        // session count is independent), so org-level serialization is needless
        // contention. Locking the user row serializes only concurrent logins for
        // the SAME user, preventing over-eviction from race-counted tokens.
        //
        // The user entity is always already managed in the caller's persistence
        // context (loaded via findWithRolesById during login/register), so
        // merge() is a no-op — just returns the existing instance.
        entityManager.lock(user, LockModeType.PESSIMISTIC_WRITE);
        // The session limit is a positive count. Clamp defensively so a bad
        // stored value can never make the eviction loop index past the list,
        // which would surface as a 500 on every login through that client.
        int max = Math.max(1, sessionSettingsService.maxSessionsPerUser(organisation, client));
        List<OrganisationRefreshToken> active =
                refreshTokenRepository.findActiveByUserIdOrderByExpiresAtAsc(userId, Instant.now());
        // +1: a new session is about to be issued after this call.
        int excess = Math.max(0, active.size() - max + 1);
        for (int i = 0; i < excess && i < active.size(); i++) {
            active.get(i).setEvictedAt(Instant.now());
        }
    }

    /**
     * Issues a refresh token that remembers which client created it, so the
     * correct per-client session settings are applied on rotation.
     */
    @Transactional
    public String issueWithClient(OrganisationUser subject, Duration ttl, String clientKey) {
        return issueWithClient(subject, ttl, clientKey, null, null, null, null);
    }

    /**
     * Issues a refresh token with full session context: client, IP, user-agent
     * and session id. All parameters are nullable (backwards-compatible with
     * the simpler overload above).
     */
    @Transactional
    public String issueWithClient(OrganisationUser subject, Duration ttl, String clientKey,
                                  String ipAddress, String userAgent, String sessionId) {
        return issueWithClient(subject, ttl, clientKey, ipAddress, userAgent, sessionId, null);
    }

    /**
     * Issues a refresh token with full session context: client, IP, user-agent,
     * session id and source hostname. All parameters are nullable.
     */
    @Transactional
    public String issueWithClient(OrganisationUser subject, Duration ttl, String clientKey,
                                  String ipAddress, String userAgent, String sessionId, String hostname) {
        String rawToken = RefreshTokens.generateRaw();
        OrganisationRefreshToken token = createToken(subject, RefreshTokens.hash(rawToken),
                Instant.now().plus(ttl));
        token.setClientKey(clientKey);
        token.setIpAddress(ipAddress);
        token.setUserAgent(userAgent);
        token.setSessionId(sessionId);
        token.setHostname(hostname);
        save(token);
        return rawToken;
    }

    /** The IP the session was last used from (sign-in or last refresh), or null. */
    @Transactional
    public String ipOf(String rawToken) {
        return refreshTokenRepository.findByTokenHash(RefreshTokens.hash(rawToken))
                .map(OrganisationRefreshToken::getIpAddress)
                .orElse(null);
    }

    /** Records the IP a rotated token was refreshed from, so the session shows
     * where it was last used and the next change is noticed against it. */
    @Transactional
    public void recordIp(String rawToken, String ip) {
        refreshTokenRepository.findByTokenHash(RefreshTokens.hash(rawToken))
                .ifPresent(token -> token.setIpAddress(ip));
    }

    /** Returns the client that originally issued this token, or null. */
    @Transactional
    public OrganisationClient clientOf(String rawToken) {
        return refreshTokenRepository.findByTokenHash(RefreshTokens.hash(rawToken))
                .map(t -> t.getClientKey())
                .filter(k -> k != null && !k.isBlank())
                .flatMap(clientRepository::findByClientKey)
                .orElse(null);
    }

    @Override
    protected OrganisationRefreshToken createToken(OrganisationUser subject, String tokenHash, Instant expiresAt) {
        OrganisationRefreshToken token = new OrganisationRefreshToken();
        token.setTokenHash(tokenHash);
        token.setOrganisationUser(subject);
        token.setExpiresAt(expiresAt);
        return token;
    }

    @Override
    protected void save(OrganisationRefreshToken token) {
        refreshTokenRepository.save(token);
    }

    @Override
    protected Optional<OrganisationRefreshToken> findByTokenHash(String tokenHash) {
        return refreshTokenRepository.findByTokenHash(tokenHash);
    }

    @Override
    protected OrganisationUser subjectOf(OrganisationRefreshToken token) {
        return token.getOrganisationUser();
    }

    @Override
    protected boolean subjectEnabled(OrganisationUser subject) {
        return subject.isEnabled();
    }

    @Override
    protected Long subjectIdOf(OrganisationUser subject) {
        return subject.getId();
    }

    @Override
    protected boolean isRevoked(OrganisationRefreshToken token) {
        return token.isRevoked();
    }

    @Override
    protected boolean isEvicted(OrganisationRefreshToken token) {
        return token.isEvicted();
    }

    @Override
    protected boolean isExpired(OrganisationRefreshToken token) {
        return token.isExpired();
    }

    @Override
    protected void markRevoked(OrganisationRefreshToken token) {
        token.setRevokedAt(Instant.now());
    }

    /** A rotated organisation token inherits the full session context of its
     * parent, so the session stays visible in the admin session list, remains
     * revocable by session id, keeps its per-client TTL overrides and still
     * dedups a same-IP re-login onto the existing session. */
    @Override
    protected void inheritContext(OrganisationRefreshToken from, OrganisationRefreshToken to) {
        to.setSessionId(from.getSessionId());
        to.setClientKey(from.getClientKey());
        to.setIpAddress(from.getIpAddress());
        to.setUserAgent(from.getUserAgent());
        to.setHostname(from.getHostname());
    }

    /** Signs these users out everywhere, as {@link #revokeAllForUser} does for one. */
    @Transactional
    public void revokeAllForUsers(Collection<Long> userIds) {
        if (!userIds.isEmpty()) {
            refreshTokenRepository.revokeAllForUsers(userIds, Instant.now());
        }
    }

    @Override
    protected void revokeAllForSubject(Long subjectId, Instant now) {
        refreshTokenRepository.revokeAllForUser(subjectId, now);
    }

    @Override
    protected void deleteExpiredOrRevoked(Instant now) {
        refreshTokenRepository.deleteExpiredOrRevoked(now);
    }

    @Override
    protected void onReuseDetected(OrganisationUser subject) {
        audit.logPersisted(LogLevel.ERROR, LogCategory.SECURITY, AuthAuditService.ORG_TOKEN_REUSE,
                identifierOf(subject), subject.getOrganisation().getSlug(), subject.getOrganisation().getId(), "token reuse detected");
    }

    private String identifierOf(OrganisationUser user) {
        // First non-null identifier, so phone-only users stay attributable.
        return user.getUsername() != null ? user.getUsername()
                : user.getPrimaryEmail() != null ? user.getPrimaryEmail()
                : user.getPrimaryPhone() != null ? user.getPrimaryPhone() : "unknown";
    }
}
