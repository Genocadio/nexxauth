package com.nexxserve.nexxauth.repository;

import com.nexxserve.nexxauth.entity.PlatformMembership;
import com.nexxserve.nexxauth.entity.Role;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.List;
import java.util.Optional;

public interface PlatformMembershipRepository extends JpaRepository<PlatformMembership, Long> {

    /** The account's membership in the platform with this slug, for per-request auth. */
    @EntityGraph(attributePaths = "platform")
    Optional<PlatformMembership> findByPlatformUserIdAndPlatformSlug(Long platformUserId, String slug);

    Optional<PlatformMembership> findByPlatformIdAndPlatformUserId(Long platformId, Long platformUserId);

    @EntityGraph(attributePaths = "platform")
    List<PlatformMembership> findByPlatformUserIdOrderByCreatedAtAsc(Long platformUserId);

    @EntityGraph(attributePaths = "platformUser")
    List<PlatformMembership> findByPlatformIdOrderByCreatedAtAsc(Long platformId);

    /** Row-locked so two admins demoting or removing each other at once
     * cannot leave a platform without a super user. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<PlatformMembership> findByPlatformIdAndRole(Long platformId, Role role);

    /** Whether the account has this role on a platform that requires two-step sign-in for super users. */
    boolean existsByPlatformUserIdAndRoleAndPlatformSuperUserTwoStepRequiredTrue(Long platformUserId, Role role);

    boolean existsByPlatformIdAndPlatformUserEmail(Long platformId, String email);

    long countByPlatformId(Long platformId);
}
