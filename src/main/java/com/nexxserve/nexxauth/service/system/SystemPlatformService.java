package com.nexxserve.nexxauth.service.system;

import com.nexxserve.nexxauth.dto.response.PlatformServicesResponse;
import com.nexxserve.nexxauth.dto.response.SystemOverviewResponse;
import com.nexxserve.nexxauth.dto.response.SystemPlatformDetail;
import com.nexxserve.nexxauth.dto.response.SystemPlatformSummary;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.NotifyChannel;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.Platform;
import com.nexxserve.nexxauth.entity.PlatformService;
import com.nexxserve.nexxauth.entity.PlatformUser;
import com.nexxserve.nexxauth.exception.ResourceNotFoundException;
import com.nexxserve.nexxauth.repository.OrganisationRepository;
import com.nexxserve.nexxauth.repository.PlatformMembershipRepository;
import com.nexxserve.nexxauth.repository.PlatformRepository;
import com.nexxserve.nexxauth.repository.PlatformUserRepository;
import com.nexxserve.nexxauth.security.system.SystemOwnerPrincipal;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.notify.NexxnotifyAdminApi;
import com.nexxserve.nexxauth.service.notify.NotifyChannelAvailability;
import com.nexxserve.nexxauth.service.organisation.OrgKeyService;
import com.nexxserve.nexxauth.service.organisation.OrganisationClientService;
import com.nexxserve.nexxauth.service.platform.PlatformServicePolicy;
import com.nexxserve.nexxauth.service.platform.RefreshTokenService;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What the system owner sees and changes across platforms. Every change is
 * recorded in the affected platform's own audit log, so its members can see
 * what the system owner did.
 */
@Service
public class SystemPlatformService {

    private final SystemMetrics metrics;
    private final PlatformRepository platforms;
    private final OrganisationRepository organisations;
    private final PlatformUserRepository platformUsers;
    private final PlatformMembershipRepository memberships;
    private final PlatformServicePolicy policy;
    private final OrganisationClientService clients;
    private final OrgKeyService keys;
    private final RefreshTokenService refreshTokens;
    private final NexxnotifyAdminApi nexxnotify;
    private final AuthAuditService audit;
    private final NotifyChannelAvailability availability;

    public SystemPlatformService(SystemMetrics metrics, PlatformRepository platforms,
                                 OrganisationRepository organisations, PlatformUserRepository platformUsers,
                                 PlatformMembershipRepository memberships, PlatformServicePolicy policy,
                                 OrganisationClientService clients, OrgKeyService keys,
                                 RefreshTokenService refreshTokens, NexxnotifyAdminApi nexxnotify,
                                 NotifyChannelAvailability availability,
                                 AuthAuditService audit) {
        this.metrics = metrics;
        this.platforms = platforms;
        this.organisations = organisations;
        this.platformUsers = platformUsers;
        this.memberships = memberships;
        this.policy = policy;
        this.clients = clients;
        this.keys = keys;
        this.refreshTokens = refreshTokens;
        this.availability = availability;
        this.nexxnotify = nexxnotify;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public SystemOverviewResponse overview() {
        Instant since = Instant.now().minus(Duration.ofHours(24));
        return new SystemOverviewResponse(metrics.count("platforms"), metrics.count("organisations"),
                metrics.count("platform_users"), metrics.liveOrganisationUsers(),
                metrics.count("organisation_clients"),
                metrics.byStatusSince("notification_deliveries", since),
                metrics.byStatusSince("payments", since), nexxnotify.configured());
    }

    @Transactional(readOnly = true)
    public List<SystemPlatformSummary> list() {
        return metrics.platforms().stream().map(this::summary).toList();
    }

    @Transactional(readOnly = true)
    public SystemPlatformDetail detail(String slug) {
        Platform platform = platform(slug);
        return new SystemPlatformDetail(summary(metrics.platform(platform.getId())),
                policy.describe(platform.getId(), availability.system()), metrics.members(platform.getId()),
                metrics.organisations(platform.getId()), platform.isSuperUserTwoStepRequired());
    }

    /**
     * Requires (or stops requiring) two-step sign-in for the platform's super
     * users, from their next sign-in: their authenticator app, else an emailed
     * code, which they can then no longer turn off.
     */
    @Transactional
    public SystemPlatformDetail setSuperUserTwoStep(SystemOwnerPrincipal owner, String slug, boolean required) {
        Platform platform = platform(slug);
        platform.setSuperUserTwoStepRequired(required);
        platforms.save(platform);
        record(owner, platform, AuthAuditService.SYSTEM_SUPER_USER_TWO_STEP_CHANGED,
                required ? "required" : "optional");
        return detail(slug);
    }

    @Transactional
    public PlatformServicesResponse setService(SystemOwnerPrincipal owner, String slug, PlatformService service,
                                               boolean enabled) {
        Platform platform = platform(slug);
        policy.setService(platform, service, enabled);
        record(owner, platform, AuthAuditService.SYSTEM_SERVICE_CHANGED, service + (enabled ? " on" : " off"));
        return policy.describe(platform.getId(), availability.system());
    }

    @Transactional
    public PlatformServicesResponse setChannelAllowed(SystemOwnerPrincipal owner, String slug, NotifyChannel channel,
                                                      boolean allowed) {
        Platform platform = platform(slug);
        policy.setChannelAllowed(platform, channel, allowed);
        record(owner, platform, AuthAuditService.SYSTEM_NOTIFY_CHANNEL_CHANGED,
                channel.apiName() + (allowed ? " allowed" : " withheld"));
        return policy.describe(platform.getId(), availability.system());
    }

    /** Disables or re-enables a member's account. It is one account across every platform it
     * belongs to; disabling also ends its console sessions. */
    @Transactional
    public void setMemberEnabled(SystemOwnerPrincipal owner, String slug, Long userId, boolean enabled) {
        Platform platform = platform(slug);
        memberships.findByPlatformUserIdAndPlatformSlug(userId, slug)
                .orElseThrow(() -> new ResourceNotFoundException("Member not found"));
        PlatformUser user = platformUsers.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Member not found"));
        user.setEnabled(enabled);
        platformUsers.save(user);
        if (!enabled) {
            refreshTokens.revokeAllForUser(userId);
        }
        record(owner, platform, AuthAuditService.SYSTEM_PLATFORM_USER_CHANGED,
                user.getEmail() + (enabled ? " enabled" : " disabled"));
    }

    @Transactional
    public void setClientEnabled(SystemOwnerPrincipal owner, String slug, Long organisationId, Long clientId,
                                 boolean enabled) {
        Platform platform = platform(slug);
        Organisation organisation = organisation(platform, organisationId);
        String name = clients.setEnabled(organisation, clientId, enabled).getName();
        record(owner, platform, AuthAuditService.SYSTEM_CLIENT_CHANGED,
                organisation.getSlug() + "/" + name + (enabled ? " enabled" : " disabled"));
    }

    /** Retires the organisation's signing key and makes a fresh one active; tokens already
     * signed keep verifying until they expire (revoke a key to cut them off). */
    @Transactional
    public void rotateKey(SystemOwnerPrincipal owner, String slug, Long organisationId) {
        Platform platform = platform(slug);
        Organisation organisation = organisation(platform, organisationId);
        String kid = keys.rotateKey(organisation).getKid();
        record(owner, platform, AuthAuditService.SYSTEM_KEY_ROTATED, organisation.getSlug() + " kid=" + kid);
    }

    private SystemPlatformSummary summary(SystemMetrics.PlatformCounts c) {
        return new SystemPlatformSummary(c.slug(), c.name(), c.createdAt(), c.organisations(), c.members(),
                c.organisationUsers(), c.clients(), policy.serviceEnabled(c.id(), PlatformService.NEXXNOTIFY),
                policy.serviceEnabled(c.id(), PlatformService.NEXXPAY));
    }

    private Platform platform(String slug) {
        return platforms.findBySlug(slug).orElseThrow(() -> new ResourceNotFoundException("Platform not found"));
    }

    private Organisation organisation(Platform platform, Long organisationId) {
        return organisations.findByIdAndPlatformId(organisationId, platform.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Organisation not found"));
    }

    private void record(SystemOwnerPrincipal owner, Platform platform, String event, String detail) {
        audit.logPlatform(LogLevel.WARN, LogCategory.CONFIG, event, owner.auditName(), platform, detail);
    }
}
