package com.nexxserve.nexxauth.service.platform;

import com.nexxserve.nexxauth.entity.Platform;
import com.nexxserve.nexxauth.entity.PlatformMembership;
import com.nexxserve.nexxauth.entity.Role;
import com.nexxserve.nexxauth.exception.ForbiddenException;
import com.nexxserve.nexxauth.exception.ResourceNotFoundException;
import com.nexxserve.nexxauth.repository.PlatformMembershipRepository;
import com.nexxserve.nexxauth.repository.PlatformRepository;
import com.nexxserve.nexxauth.security.AuthenticatedUser;
import com.nexxserve.nexxauth.security.OrgActor;
import org.springframework.stereotype.Component;

/**
 * Shared platform lookup and access checks so every platform-scoped service
 * enforces the same membership rules without repetition.
 */
@Component
public class PlatformAccess {

    private final PlatformRepository platformRepository;
    private final PlatformMembershipRepository membershipRepository;

    public PlatformAccess(PlatformRepository platformRepository, PlatformMembershipRepository membershipRepository) {
        this.platformRepository = platformRepository;
        this.membershipRepository = membershipRepository;
    }

    public Platform findPlatform(String slug) {
        return platformRepository.findBySlug(slug)
                .orElseThrow(() -> ResourceNotFoundException.of("Platform", slug));
    }

    /** The console account making the request; other callers (org users,
     * app clients) are refused. */
    public static AuthenticatedUser requireAccount(Object requester) {
        if (requester instanceof AuthenticatedUser account) {
            return account;
        }
        throw new ForbiddenException("Sign in with a console account to do this");
    }

    /** Any member of the platform may read its data. */
    public void requireMember(Platform platform, OrgActor requester) {
        if (roleIn(platform, requester) == null) {
            throw new ForbiddenException("You do not have access to this platform");
        }
    }

    /** Writes additionally require the super user role. */
    public void requireSuperUser(Platform platform, OrgActor requester) {
        Role role = roleIn(platform, requester);
        if (role == null) {
            throw new ForbiddenException("You do not have access to this platform");
        }
        if (role != Role.SUPER_USER) {
            throw new ForbiddenException("Only super users can perform this action");
        }
    }

    /**
     * The requester's role in {@code platform}, or {@code null} when not a
     * member. The principal carries the role in the platform its request path
     * names; any other platform (e.g. one passed as a query parameter) is
     * looked up.
     */
    private Role roleIn(Platform platform, OrgActor requester) {
        if (platform.getId().equals(requester.platformId())) {
            return requester.platformRole();
        }
        if (requester instanceof AuthenticatedUser account) {
            return membershipRepository.findByPlatformIdAndPlatformUserId(platform.getId(), account.id())
                    .map(PlatformMembership::getRole)
                    .orElse(null);
        }
        return null;
    }
}
