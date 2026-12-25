package com.nexxserve.nexxauth.repository;

import java.util.Collection;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Page;
import com.nexxserve.nexxauth.entity.OrganisationRefreshToken;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface OrganisationRefreshTokenRepository extends JpaRepository<OrganisationRefreshToken, Long> {

    /** Row-locked lookup so concurrent refreshes of the same token serialise:
     *  exactly one caller observes {@code revokedAt = null} and rotates, the
     *  other waits, then sees the revoked token and trips reuse detection. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<OrganisationRefreshToken> findByTokenHash(String tokenHash);

    /** Live sessions of a user (not revoked, not evicted, not expired), oldest first. */
    @Query("""
            select rt from OrganisationRefreshToken rt
            where rt.organisationUser.id = :userId and rt.revokedAt is null and rt.evictedAt is null
              and rt.expiresAt > :now
            order by rt.expiresAt asc""")
    List<OrganisationRefreshToken> findActiveByUserIdOrderByExpiresAtAsc(@Param("userId") Long userId,
                                                                         @Param("now") Instant now);

    @Modifying
    @Query("""
            delete from OrganisationRefreshToken rt
            where rt.revokedAt is not null or rt.evictedAt is not null or rt.expiresAt < :now""")
    void deleteExpiredOrRevoked(@Param("now") Instant now);

    // No clearAutomatically: clearing the persistence context here would discard
    // pending entity changes in the same tx.
    @Modifying
    @Query("""
            update OrganisationRefreshToken rt set rt.revokedAt = :now
            where rt.organisationUser.id = :userId and rt.revokedAt is null""")
    void revokeAllForUser(@Param("userId") Long userId, @Param("now") Instant now);

    /** As {@link #revokeAllForUser}, for many users at once. */
    @Modifying
    @Query("""
            update OrganisationRefreshToken rt set rt.revokedAt = :now
            where rt.organisationUser.id in :userIds and rt.revokedAt is null""")
    int revokeAllForUsers(@Param("userIds") Collection<Long> userIds, @Param("now") Instant now);

    // -------------------------------------------------------------------------
    // Session management queries
    // -------------------------------------------------------------------------

    /** All tokens (any state) for a given session id. */
    List<OrganisationRefreshToken> findBySessionId(String sessionId);

    /** Find existing active session by user + IP + user-agent for dedup. */
    @Query("""
            select rt from OrganisationRefreshToken rt
            where rt.organisationUser.id = :userId
              and rt.ipAddress = :ipAddress
              and rt.userAgent = :userAgent
              and rt.sessionId is not null
              and rt.revokedAt is null and rt.evictedAt is null
              and rt.expiresAt > :now
            order by rt.createdAt desc""")
    List<OrganisationRefreshToken> findActiveByUserAndIpAndAgent(
            @Param("userId") Long userId,
            @Param("ipAddress") String ipAddress,
            @Param("userAgent") String userAgent,
            @Param("now") Instant now);

    /**
     * A page of an organisation's session ids, active sessions first, then the
     * most recently used. Narrowed to one user, or to one client
     * ({@code withoutClient}: sessions opened without any).
     */
    @Query(value = """
            select rt.sessionId from OrganisationRefreshToken rt
            where rt.organisationUser.organisation.id = :organisationId and rt.sessionId is not null
              and (:userId is null or rt.organisationUser.id = :userId)
              and (:clientKey is null or rt.clientKey = :clientKey)
              and (:withoutClient = false or rt.clientKey is null)
            group by rt.sessionId
            order by max(case when rt.revokedAt is null and rt.evictedAt is null and rt.expiresAt > :now
                              then 1 else 0 end) desc,
                     max(rt.createdAt) desc, rt.sessionId""",
            countQuery = """
            select count(distinct rt.sessionId) from OrganisationRefreshToken rt
            where rt.organisationUser.organisation.id = :organisationId and rt.sessionId is not null
              and (:userId is null or rt.organisationUser.id = :userId)
              and (:clientKey is null or rt.clientKey = :clientKey)
              and (:withoutClient = false or rt.clientKey is null)""")
    Page<String> findSessionIds(@Param("organisationId") Long organisationId, @Param("userId") Long userId,
                                @Param("clientKey") String clientKey, @Param("withoutClient") boolean withoutClient,
                                @Param("now") Instant now, Pageable pageable);

    /** Across the sessions {@link #findSessionIds} would list: [sessions, active sessions, users]. */
    @Query("""
            select count(distinct rt.sessionId),
                   count(distinct case when rt.revokedAt is null and rt.evictedAt is null and rt.expiresAt > :now
                                       then rt.sessionId end),
                   count(distinct rt.organisationUser.id)
            from OrganisationRefreshToken rt
            where rt.organisationUser.organisation.id = :organisationId and rt.sessionId is not null
              and (:userId is null or rt.organisationUser.id = :userId)
              and (:clientKey is null or rt.clientKey = :clientKey)
              and (:withoutClient = false or rt.clientKey is null)""")
    List<Object[]> countSessions(@Param("organisationId") Long organisationId, @Param("userId") Long userId,
                                 @Param("clientKey") String clientKey, @Param("withoutClient") boolean withoutClient,
                                 @Param("now") Instant now);

    /** Every token of these sessions, newest expiry first, with their users. */
    @Query("""
            select rt from OrganisationRefreshToken rt join fetch rt.organisationUser u
            where u.organisation.id = :organisationId and rt.sessionId in :sessionIds
            order by rt.expiresAt desc""")
    List<OrganisationRefreshToken> findBySessionIds(@Param("organisationId") Long organisationId,
                                                    @Param("sessionIds") Collection<String> sessionIds);

    /** Revoke all tokens for a session, scoped to one organisation. */
    @Modifying
    @Query("""
            update OrganisationRefreshToken rt set rt.revokedAt = :now
            where rt.sessionId = :sessionId
              and rt.organisationUser.organisation.id = :organisationId
              and rt.revokedAt is null""")
    void revokeBySessionIdAndOrganisationId(@Param("sessionId") String sessionId,
                                            @Param("organisationId") Long organisationId,
                                            @Param("now") Instant now);

    /** Revoke all tokens for a session that belong to a specific user. */
    @Modifying
    @Query("""
            update OrganisationRefreshToken rt set rt.revokedAt = :now
            where rt.sessionId = :sessionId
              and rt.organisationUser.id = :userId
              and rt.revokedAt is null""")
    void revokeBySessionIdAndUserId(@Param("sessionId") String sessionId,
                                    @Param("userId") Long userId,
                                    @Param("now") Instant now);

    /** Count active sessions (distinct session_ids) for a user in an org. */
    @Query("""
            select count(distinct rt.sessionId) from OrganisationRefreshToken rt
            where rt.organisationUser.id = :userId
              and rt.sessionId is not null
              and rt.revokedAt is null and rt.evictedAt is null
              and rt.expiresAt > :now""")
    long countActiveSessionsByUserId(@Param("userId") Long userId, @Param("now") Instant now);

    /** All tokens for a session, including revoked/expired, ordered by creation. */
    List<OrganisationRefreshToken> findBySessionIdOrderByCreatedAtAsc(String sessionId);

    /** Count active tokens for an organisation (not revoked, not evicted, not expired). */
    @Query("""
            select count(rt) from OrganisationRefreshToken rt
            where rt.organisationUser.organisation.id = :organisationId
              and rt.revokedAt is null and rt.evictedAt is null
              and rt.expiresAt > :now""")
    long countActiveByOrganisationId(@Param("organisationId") Long organisationId, @Param("now") Instant now);
}
