package com.nexxserve.nexxauth.repository;

import com.nexxserve.nexxauth.entity.PlatformUser;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface PlatformUserRepository extends JpaRepository<PlatformUser, Long> {

    Optional<PlatformUser> findByEmail(String email);

    boolean existsByEmail(String email);

    /** Accounts created before {@code cutoff} that never created or joined a
     * platform and have no open invitation to accept. */
    @Query("""
            select u.id from PlatformUser u
            where u.firstJoinedAt is null and u.createdAt < :cutoff
              and not exists (select i.id from PlatformInvitation i
                              where i.email = u.email
                                and i.status = com.nexxserve.nexxauth.entity.InvitationStatus.PENDING
                                and i.expiresAt > :now)""")
    List<Long> findAbandonedIds(@Param("cutoff") Instant cutoff, @Param("now") Instant now);

    @Modifying
    @Query("delete from PlatformUser u where u.id in :ids")
    void deleteAllByIdIn(@Param("ids") List<Long> ids);
}
