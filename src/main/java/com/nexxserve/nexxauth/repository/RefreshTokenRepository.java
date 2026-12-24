package com.nexxserve.nexxauth.repository;

import com.nexxserve.nexxauth.entity.RefreshToken;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    /** Row-locked lookup so concurrent refreshes of the same token serialise:
     *  exactly one caller rotates, the other sees the revoked token and trips
     *  reuse detection. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<RefreshToken> findByTokenHash(String tokenHash);

    @Modifying
    @Query("delete from RefreshToken rt where rt.revokedAt is not null or rt.expiresAt < :now")
    void deleteExpiredOrRevoked(@Param("now") Instant now);

    // No clearAutomatically: clearing the persistence context here would discard
    // pending entity changes (e.g. an unflushed password update) in the same tx.
    @Modifying
    @Query("""
            update RefreshToken rt set rt.revokedAt = :now
            where rt.platformUser.id = :userId and rt.revokedAt is null""")
    void revokeAllForUser(@Param("userId") Long userId, @Param("now") Instant now);

    @Modifying
    @Query("delete from RefreshToken rt where rt.platformUser.id in :userIds")
    void deleteAllForUsers(@Param("userIds") List<Long> userIds);
}
