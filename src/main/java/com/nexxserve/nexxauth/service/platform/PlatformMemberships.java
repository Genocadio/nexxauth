package com.nexxserve.nexxauth.service.platform;

import com.nexxserve.nexxauth.entity.Platform;
import com.nexxserve.nexxauth.entity.PlatformMembership;
import com.nexxserve.nexxauth.entity.PlatformUser;
import com.nexxserve.nexxauth.entity.Role;
import com.nexxserve.nexxauth.repository.PlatformMembershipRepository;
import com.nexxserve.nexxauth.repository.PlatformUserRepository;
import org.springframework.stereotype.Component;

import java.time.Instant;

/** Adds an account to a platform: the one way memberships are created. */
@Component
public class PlatformMemberships {

    private final PlatformMembershipRepository membershipRepository;
    private final PlatformUserRepository platformUserRepository;

    public PlatformMemberships(PlatformMembershipRepository membershipRepository,
                               PlatformUserRepository platformUserRepository) {
        this.membershipRepository = membershipRepository;
        this.platformUserRepository = platformUserRepository;
    }

    /** Makes {@code account} a member of {@code platform} with {@code role},
     * marking when it first joined a platform (which exempts it from the
     * clean-up of accounts that never join one). */
    public PlatformMembership join(Platform platform, PlatformUser account, Role role) {
        if (account.getFirstJoinedAt() == null) {
            account.setFirstJoinedAt(Instant.now());
            platformUserRepository.save(account);
        }
        return membershipRepository.save(new PlatformMembership(platform, account, role));
    }
}
