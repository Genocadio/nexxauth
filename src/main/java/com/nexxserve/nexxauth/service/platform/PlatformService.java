package com.nexxserve.nexxauth.service.platform;

import com.nexxserve.nexxauth.dto.request.CreatePlatformRequest;
import com.nexxserve.nexxauth.dto.response.PlatformResponse;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.Platform;
import com.nexxserve.nexxauth.entity.PlatformUser;
import com.nexxserve.nexxauth.entity.Role;
import com.nexxserve.nexxauth.exception.ConflictException;
import com.nexxserve.nexxauth.exception.ResourceNotFoundException;
import com.nexxserve.nexxauth.mapper.PlatformMapper;
import com.nexxserve.nexxauth.repository.PlatformMembershipRepository;
import com.nexxserve.nexxauth.repository.PlatformRepository;
import com.nexxserve.nexxauth.repository.PlatformUserRepository;
import com.nexxserve.nexxauth.security.AuthenticatedUser;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.util.Slugs;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Creating platforms and reading their details. */
@Service
public class PlatformService {

    private final PlatformRepository platformRepository;
    private final PlatformUserRepository platformUserRepository;
    private final PlatformMembershipRepository membershipRepository;
    private final PlatformMemberships memberships;
    private final PlatformMapper platformMapper;
    private final PlatformAccess platformAccess;
    private final AuthAuditService audit;

    /** Public origin of this backend ({@code BACKEND_PUBLIC_URL}), used to
     * build the platform's copiable API base URL shown on the console. */
    @Value("${app.cors.backend-origin:}")
    private String backendOrigin;

    public PlatformService(PlatformRepository platformRepository, PlatformUserRepository platformUserRepository,
                           PlatformMembershipRepository membershipRepository, PlatformMemberships memberships,
                           PlatformMapper platformMapper, PlatformAccess platformAccess, AuthAuditService audit) {
        this.platformRepository = platformRepository;
        this.platformUserRepository = platformUserRepository;
        this.membershipRepository = membershipRepository;
        this.memberships = memberships;
        this.platformMapper = platformMapper;
        this.platformAccess = platformAccess;
        this.audit = audit;
    }

    /**
     * Creates a platform with the requester as its first super user. The slug
     * is derived from the name when not given; an explicitly requested slug is
     * never silently renamed, so a taken one is rejected outright.
     */
    @Transactional
    public PlatformResponse createPlatform(AuthenticatedUser requester, CreatePlatformRequest request) {
        PlatformAccess.requireAccount(requester);
        PlatformUser creator = platformUserRepository.findById(requester.id())
                .orElseThrow(() -> ResourceNotFoundException.of("User", requester.id()));
        Platform platform = new Platform();
        platform.setName(request.name());
        platform.setSlug(resolveSlug(request));
        platformRepository.save(platform);
        memberships.join(platform, creator, Role.SUPER_USER);
        auditCreatedAfterCommit(platform, creator.getEmail());
        return platformMapper.toResponse(platform, 1, apiBaseUrl(platform.getSlug()));
    }

    @Transactional(readOnly = true)
    public PlatformResponse getPlatform(String slug, AuthenticatedUser requester) {
        Platform platform = platformAccess.findPlatform(slug);
        platformAccess.requireMember(platform, requester);
        long memberCount = membershipRepository.countByPlatformId(platform.getId());
        return platformMapper.toResponse(platform, memberCount, apiBaseUrl(platform.getSlug()));
    }

    /** Audit rows are written in their own transaction, which cannot see the
     * platform until this one commits (the row references it). */
    private void auditCreatedAfterCommit(Platform platform, String creatorEmail) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                audit.logPlatform(LogLevel.INFO, LogCategory.USER_MANAGEMENT, AuthAuditService.PLATFORM_CREATED,
                        creatorEmail, platform, null);
            }
        });
    }

    private String resolveSlug(CreatePlatformRequest request) {
        String slug = request.slug();
        if (slug == null || slug.isBlank()) {
            return Slugs.uniqueSlug(Slugs.slugify(request.name()),
                    candidate -> Slugs.isReservedPlatformSlug(candidate) || platformRepository.existsBySlug(candidate));
        }
        if (Slugs.isReservedPlatformSlug(slug) || platformRepository.existsBySlug(slug)) {
            throw new ConflictException("A platform with slug " + slug + " already exists");
        }
        return slug;
    }

    /** {@code https://api.example.com/acme} — the public API base of a platform,
     * surfaced on the dashboards. Null when the backend's public origin is not
     * configured. */
    private String apiBaseUrl(String slug) {
        if (backendOrigin == null || backendOrigin.isBlank()) {
            return null;
        }
        return backendOrigin.replaceAll("/+$", "") + "/" + slug;
    }
}
