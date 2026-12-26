package com.nexxserve.nexxauth.service.organisation;

import com.nexxserve.nexxauth.exception.ForbiddenException;
import com.nexxserve.nexxauth.security.client.ClientPrincipal;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.platform.PlatformAccess;
import com.nexxserve.nexxauth.dto.request.CreateOrganisationClientRequest;
import com.nexxserve.nexxauth.dto.request.UpdateOrganisationClientRequest;
import com.nexxserve.nexxauth.dto.response.EffectiveClientSettingsResponse;
import com.nexxserve.nexxauth.dto.response.OrganisationClientLinkResponse;
import com.nexxserve.nexxauth.dto.response.OrganisationClientResponse;
import com.nexxserve.nexxauth.entity.ClientService;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationClient;
import com.nexxserve.nexxauth.entity.Platform;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.exception.ConflictException;
import com.nexxserve.nexxauth.exception.ResourceNotFoundException;
import com.nexxserve.nexxauth.mapper.OrganisationClientMapper;
import com.nexxserve.nexxauth.repository.OrganisationClientLinkRepository;
import com.nexxserve.nexxauth.repository.OrganisationClientRepository;
import com.nexxserve.nexxauth.security.client.ClientCache;
import com.nexxserve.nexxauth.security.client.ClientTokens;
import com.nexxserve.nexxauth.security.OrgActor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Map;

/**
 * Clients of an organisation (the external apps that talk to its API).
 * Management is a platform super-user action (reads: any platform member or
 * org user with read access). The client type drives {@code requireAuthentication}
 * (WEB never, SERVER always, apps configurable) and whether a static token is
 * generated — the token is shown once on create/rotate and only its hash is stored.
 */
@Service
public class OrganisationClientService {

    private final OrganisationClientRepository clientRepository;
    private final OrganisationClientLinkRepository linkRepository;
    private final OrganisationClientMapper clientMapper;
    private final PlatformAccess platformAccess;
    private final OrganisationAccess organisationAccess;
    private final ClientSettingsApplier settings;
    private final OrganisationSessionSettingsService sessionSettings;
    private final AuthAuditService audit;
    private final ClientCache clientCache;

    public OrganisationClientService(OrganisationClientRepository clientRepository,
                                     OrganisationClientLinkRepository linkRepository,
                                     OrganisationClientMapper clientMapper,
                                     PlatformAccess platformAccess,
                                     OrganisationAccess organisationAccess,
                                     ClientSettingsApplier settings,
                                     OrganisationSessionSettingsService sessionSettings,
                                     AuthAuditService audit,
                                     ClientCache clientCache) {
        this.clientRepository = clientRepository;
        this.linkRepository = linkRepository;
        this.clientMapper = clientMapper;
        this.platformAccess = platformAccess;
        this.organisationAccess = organisationAccess;
        this.settings = settings;
        this.sessionSettings = sessionSettings;
        this.audit = audit;
        this.clientCache = clientCache;
    }

    /** Drops the cached {@code X-Client-Id → client} entry once the current
     * transaction commits, so a disabled/rotated/deleted client stops
     * authenticating immediately instead of lingering for the cache TTL.
     * Deferring to after-commit avoids a concurrent read re-caching the
     * pre-commit (stale) row. */
    private void invalidateClientCacheAfterCommit(String clientKey) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    clientCache.invalidate(clientKey);
                }
            });
        } else {
            clientCache.invalidate(clientKey);
        }
    }

    /** The system owner switching a client of {@code organisation} on or off.
     * The cached entry is dropped on commit, so a disabled client stops at once. */
    @Transactional
    public OrganisationClient setEnabled(Organisation organisation, Long clientId, boolean enabled) {
        OrganisationClient client = clientRepository.findById(clientId)
                .filter(c -> c.getOrganisation().getId().equals(organisation.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Client not found"));
        client.setEnabled(enabled);
        clientRepository.save(client);
        if (client.getClientKey() != null) {
            invalidateClientCacheAfterCommit(client.getClientKey());
        }
        return client;
    }

    @Transactional(readOnly = true)
    public List<OrganisationClientResponse> list(String platformSlug, Long organisationId, OrgActor requester) {
        Organisation organisation = resolve(platformSlug, organisationId, requester, false);
        return clientRepository.findByOrganisationIdOrderByNameAsc(organisation.getId()).stream()
                .map(client -> toResponse(client, null))
                .toList();
    }

    @Transactional(readOnly = true)
    public OrganisationClientResponse get(String platformSlug, Long organisationId, String clientKey,
                                          OrgActor requester) {
        Organisation organisation = resolve(platformSlug, organisationId, requester, false);
        return toResponse(findClientEntity(organisation, clientKey), null);
    }

    @Transactional
    public OrganisationClientResponse create(String platformSlug, Long organisationId, OrgActor requester,
                                             CreateOrganisationClientRequest request) {
        Organisation organisation = resolve(platformSlug, organisationId, requester, true);
        if (clientRepository.existsByOrganisationIdAndName(organisation.getId(), request.name())) {
            throw new ConflictException("A client named " + request.name()
                    + " already exists in this organisation");
        }
        OrganisationClient client = clientMapper.toEntity(request);
        client.setOrganisation(organisation);
        client.setClientKey(ClientTokens.generateKey());
        settings.applyNew(client, request);

        String token = null;
        if (client.isRequireAuthentication()) {
            token = ClientTokens.generate();
            client.setTokenHash(ClientTokens.hash(token));
        }
        OrganisationClient saved = clientRepository.save(client);
        audit.logPersisted(LogLevel.INFO, LogCategory.CONFIG, AuthAuditService.ORG_CLIENT_CREATED,
                requester.auditName(), organisation.getSlug(), organisation.getId(),
                saved.getName() + " (" + saved.getType() + ") services: " + saved.getServices());
        return toResponse(saved, token);
    }

    @Transactional
    public OrganisationClientResponse update(String platformSlug, Long organisationId, String clientKey,
                                             OrgActor requester, UpdateOrganisationClientRequest request) {
        Organisation organisation = resolve(platformSlug, organisationId, requester, true);
        OrganisationClient client = findClientEntity(organisation, clientKey);
        Map<String, Object> before = ClientAuditTrail.snapshot(client);

        rename(organisation, client, request.name());
        String newToken = switchAuthentication(client, request.requireAuthentication());
        settings.applyChanges(client, request);
        OrganisationClient saved = clientRepository.save(client);
        invalidateClientCacheAfterCommit(client.getClientKey());

        Map<String, Object> after = ClientAuditTrail.snapshot(saved);
        String changes = ClientAuditTrail.changes(before, after);
        if (!changes.isEmpty()) {
            audit.logPersisted(LogLevel.INFO,
                    ClientAuditTrail.touchesSecurity(before, after) ? LogCategory.SECURITY : LogCategory.CONFIG,
                    AuthAuditService.ORG_CLIENT_UPDATED, requester.auditName(), organisation.getSlug(),
                    organisation.getId(), saved.getName() + ": " + changes);
        }
        return toResponse(saved, newToken);
    }

    /** What the client really does once the organisation's defaults are filled in. */
    @Transactional
    public EffectiveClientSettingsResponse effective(String platformSlug, Long organisationId, String clientKey,
                                                     OrgActor requester) {
        Organisation organisation = resolve(platformSlug, organisationId, requester, false);
        OrganisationClient client = findClientEntity(organisation, clientKey);
        return EffectiveClientSettings.of(client, sessionSettings.settingsOf(organisation),
                linkRepository.findByClientIdOrderByIdAsc(client.getId()), clientMapper);
    }

    @Transactional
    public void delete(String platformSlug, Long organisationId, String clientKey, OrgActor requester) {
        Organisation organisation = resolve(platformSlug, organisationId, requester, true);
        OrganisationClient client = findClientEntity(organisation, clientKey);
        audit.logPersisted(LogLevel.INFO, LogCategory.SECURITY, AuthAuditService.ORG_CLIENT_DELETED,
                requester.auditName(), organisation.getSlug(), organisation.getId(), client.getName());
        clientRepository.delete(client);
        invalidateClientCacheAfterCommit(client.getClientKey());
    }

    @Transactional
    public OrganisationClientResponse rotateToken(String platformSlug, Long organisationId, String clientKey,
                                                  OrgActor requester) {
        Organisation organisation = resolve(platformSlug, organisationId, requester, true);
        OrganisationClient client = findClientEntity(organisation, clientKey);
        if (!client.isRequireAuthentication()) {
            throw new BadRequestException("This client does not require authentication, so it has no token");
        }
        String token = ClientTokens.generate();
        client.setTokenHash(ClientTokens.hash(token));
        OrganisationClient saved = clientRepository.save(client);
        invalidateClientCacheAfterCommit(client.getClientKey());
        audit.logPersisted(LogLevel.INFO, LogCategory.SECURITY, AuthAuditService.ORG_CLIENT_TOKEN_ROTATED,
                requester.auditName(), organisation.getSlug(), organisation.getId(), client.getName());
        return toResponse(saved, token);
    }

    private void rename(Organisation organisation, OrganisationClient client, String name) {
        if (name == null || name.equals(client.getName())) {
            return;
        }
        if (clientRepository.existsByOrganisationIdAndName(organisation.getId(), name)) {
            throw new ConflictException("A client named " + name + " already exists in this organisation");
        }
        client.setName(name);
    }

    /** Turns the client's token on or off as asked; returns a new token (shown once), else null. */
    private String switchAuthentication(OrganisationClient client, Boolean requested) {
        if (requested == null) {
            return null;
        }
        boolean required = settings.authenticationFor(client.getType(), requested);
        if (client.isRequireAuthentication() == required) {
            return null;
        }
        client.setRequireAuthentication(required);
        if (!required) {
            client.setTokenHash(null);
            return null;
        }
        String token = ClientTokens.generate();
        client.setTokenHash(ClientTokens.hash(token));
        return token;
    }

    // --- helpers -----------------------------------------------------------

    private OrganisationClient findClientEntity(Organisation organisation, String clientKey) {
        return clientRepository.findByClientKeyAndOrganisationId(clientKey, organisation.getId())
                .orElseThrow(() -> ResourceNotFoundException.of("Organisation client", clientKey));
    }

    private Organisation resolve(String platformSlug, Long organisationId, OrgActor requester,
                                 boolean write) {
        Platform platform = platformAccess.findPlatform(platformSlug);
        Organisation organisation = organisationAccess.findOrganisationById(platform, organisationId);
        if (write) {
            platformAccess.requireSuperUser(platform, requester);
        } else if (requester instanceof ClientPrincipal) {
            // A client has no business listing its siblings' configuration.
            throw new ForbiddenException(
                    "Clients cannot read client configuration");
        } else {
            organisationAccess.requireRead(platform, organisation, requester);
        }
        return organisation;
    }

    private OrganisationClientResponse toResponse(OrganisationClient client, String token) {
        OrganisationClientResponse base = clientMapper.toResponse(client);
        List<OrganisationClientLinkResponse> links = linkRepository.findByClientIdOrderByIdAsc(client.getId())
                .stream().map(link -> new OrganisationClientLinkResponse(
                        link.getId(), link.getOrigin(), link.isAllowCors(), link.isLimitSource(),
                        link.getCreatedAt())).toList();
        return new OrganisationClientResponse(
                base.clientKey(), base.name(), base.type(), base.requireAuthentication(),
                base.enabled(), settings.readMetadata(client.getSettings()),
                base.createdAt(), token,
                client.getAccessTokenTtlSeconds(), client.getRefreshTokenTtlSeconds(),
                client.getMaxSessionsPerUser(),
                client.isAllowRegister(), client.isAllowLogin(),
                clientMapper.splitRoles(client.getAllowedRoles()),
                client.getRoleRestrictionMode(),
                clientMapper.splitRoles(client.getAllowedAuthMethods()),
                client.isRequireMfa(),
                client.getIpAllowlist(), client.getIpDenylist(),
                client.getAllowedCountries(), client.getDeniedCountries(),
                client.isCaptchaRequired(), client.isNotifyNewDevice(), client.isNotifySuspiciousLogin(),
                links, ClientService.effective(client.getType(), client.getServices()));
    }

}
