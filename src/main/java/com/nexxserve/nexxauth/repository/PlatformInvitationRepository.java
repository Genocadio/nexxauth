package com.nexxserve.nexxauth.repository;

import com.nexxserve.nexxauth.entity.InvitationStatus;
import com.nexxserve.nexxauth.entity.PlatformInvitation;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface PlatformInvitationRepository extends JpaRepository<PlatformInvitation, Long> {

    /** For showing what a link is for (no lock: read-only). */
    @EntityGraph(attributePaths = {"platform", "invitedBy"})
    Optional<PlatformInvitation> findByTokenHash(String tokenHash);

    /** Row-locked so an invitation is answered exactly once. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @EntityGraph(attributePaths = {"platform", "invitedBy"})
    Optional<PlatformInvitation> findLockedByTokenHash(String tokenHash);

    @EntityGraph(attributePaths = "invitedBy")
    List<PlatformInvitation> findByPlatformIdAndStatusOrderByCreatedAtDesc(Long platformId, InvitationStatus status);

    @EntityGraph(attributePaths = "invitedBy")
    Optional<PlatformInvitation> findByIdAndPlatformId(Long id, Long platformId);

    List<PlatformInvitation> findByPlatformIdAndEmailAndStatus(Long platformId, String email, InvitationStatus status);

    @Query("""
            select count(i) from PlatformInvitation i
            where i.platform.id = :platformId
              and i.status = com.nexxserve.nexxauth.entity.InvitationStatus.PENDING
              and i.expiresAt > :now""")
    long countOpen(@Param("platformId") Long platformId, @Param("now") Instant now);
}
