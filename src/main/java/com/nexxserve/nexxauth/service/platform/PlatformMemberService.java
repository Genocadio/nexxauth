package com.nexxserve.nexxauth.service.platform;

import com.nexxserve.nexxauth.dto.response.PlatformMemberResponse;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.Platform;
import com.nexxserve.nexxauth.entity.PlatformMembership;
import com.nexxserve.nexxauth.entity.Role;
import com.nexxserve.nexxauth.exception.ConflictException;
import com.nexxserve.nexxauth.exception.ResourceNotFoundException;
import com.nexxserve.nexxauth.mapper.PlatformUserMapper;
import com.nexxserve.nexxauth.repository.PlatformMembershipRepository;
import com.nexxserve.nexxauth.security.AuthenticatedUser;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * A platform's members: listing them, changing their role and removing them
 * (a member may also leave). A platform always keeps at least one super user.
 */
@Service
public class PlatformMemberService {

    private final PlatformMembershipRepository membershipRepository;
    private final PlatformAccess platformAccess;
    private final PlatformUserMapper mapper;
    private final AuthAuditService audit;

    public PlatformMemberService(PlatformMembershipRepository membershipRepository, PlatformAccess platformAccess,
                                 PlatformUserMapper mapper, AuthAuditService audit) {
        this.membershipRepository = membershipRepository;
        this.platformAccess = platformAccess;
        this.mapper = mapper;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<PlatformMemberResponse> list(String slug, AuthenticatedUser requester) {
        Platform platform = platformAccess.findPlatform(slug);
        platformAccess.requireMember(platform, requester);
        return membershipRepository.findByPlatformIdOrderByCreatedAtAsc(platform.getId()).stream()
                .map(mapper::toMember)
                .toList();
    }

    @Transactional
    public PlatformMemberResponse changeRole(String slug, Long accountId, Role role, AuthenticatedUser requester) {
        Platform platform = platformAccess.findPlatform(slug);
        platformAccess.requireSuperUser(platform, requester);
        PlatformMembership member = member(platform, accountId);
        if (member.getRole() != role) {
            if (member.getRole() == Role.SUPER_USER) {
                requireAnotherSuperUser(platform, member);
            }
            member.setRole(role);
            audit.logPlatform(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.PLATFORM_USER_ROLE_CHANGED,
                    requester.email(), platform, member.getPlatformUser().getEmail() + " -> " + role);
        }
        return mapper.toMember(member);
    }

    /** Removes a member; super users only. */
    @Transactional
    public void remove(String slug, Long accountId, AuthenticatedUser requester) {
        Platform platform = platformAccess.findPlatform(slug);
        platformAccess.requireSuperUser(platform, requester);
        delete(platform, member(platform, accountId), requester);
    }

    /** The requester leaves the platform. */
    @Transactional
    public void leave(String slug, AuthenticatedUser requester) {
        Platform platform = platformAccess.findPlatform(slug);
        platformAccess.requireMember(platform, requester);
        delete(platform, member(platform, requester.id()), requester);
    }

    private void delete(Platform platform, PlatformMembership member, AuthenticatedUser requester) {
        if (member.getRole() == Role.SUPER_USER) {
            requireAnotherSuperUser(platform, member);
        }
        membershipRepository.delete(member);
        audit.logPlatform(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.PLATFORM_USER_REMOVED,
                requester.email(), platform, member.getPlatformUser().getEmail());
    }

    /** Locks the platform's super users so concurrent demotions or removals
     * serialise, then refuses to take away the last one. */
    private void requireAnotherSuperUser(Platform platform, PlatformMembership member) {
        boolean another = membershipRepository.findByPlatformIdAndRole(platform.getId(), Role.SUPER_USER).stream()
                .anyMatch(m -> !m.getId().equals(member.getId()));
        if (!another) {
            throw new ConflictException("A platform must keep at least one super user");
        }
    }

    private PlatformMembership member(Platform platform, Long accountId) {
        return membershipRepository.findByPlatformIdAndPlatformUserId(platform.getId(), accountId)
                .orElseThrow(() -> ResourceNotFoundException.of("Member", accountId));
    }
}
