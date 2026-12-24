package com.nexxserve.nexxauth.service.organisation;

import com.nexxserve.nexxauth.entity.RoleRestrictionMode;
import com.nexxserve.nexxauth.exception.ForbiddenException;
import com.nexxserve.nexxauth.security.client.ClientPrincipal;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.platform.PlatformAccess;
import com.nexxserve.nexxauth.dto.request.CreateOrganisationClientRequest;
import com.nexxserve.nexxauth.dto.request.UpdateOrganisationClientRequest;
import com.nexxserve.nexxauth.dto.response.OrganisationClientLinkResponse;
import com.nexxserve.nexxauth.dto.response.OrganisationClientResponse;
import com.nexxserve.nexxauth.entity.ClientType;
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
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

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

    private static final TypeReference<Map<String, String>> SETTINGS_TYPE = new TypeReference<>() {
    };

    private final OrganisationClientRepository clientRepository;
    private final OrganisationClientLinkRepository linkRepository;
    private final OrganisationClientMapper clientMapper;
    private final PlatformAccess platformAccess;
    private final OrganisationAccess organisationAccess;
    private final ObjectMapper objectMapper;
    private final AuthAuditService audit;
    private final ClientCache clientCache;

    public OrganisationClientService(OrganisationClientRepository clientRepository,
                                     OrganisationClientLinkRepository linkRepository,
                                     OrganisationClientMapper clientMapper,
                                     PlatformAccess platformAccess,
                                     OrganisationAccess organisationAccess,
                                     ObjectMapper objectMapper,
                                     AuthAuditService audit,
                                     ClientCache clientCache) {
        this.clientRepository = clientRepository;
        this.linkRepository = linkRepository;
        this.clientMapper = clientMapper;
        this.platformAccess = platformAccess;
        this.organisationAccess = organisationAccess;
        this.objectMapper = objectMapper;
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

        boolean requireAuth = effectiveRequireAuthentication(request.type(), request.requireAuthentication());
        rejectForcedTypeConflict(request.type(), request.requireAuthentication());

        OrganisationClient client = clientMapper.toEntity(request);
        client.setOrganisation(organisation);
        client.setClientKey(ClientTokens.generateKey());
        client.setRequireAuthentication(requireAuth);
        client.setEnabled(request.enabled() == null || request.enabled());
        client.setSettings(serializeSettings(request.settings()));
        client.setAccessTokenTtlSeconds(request.accessTokenTtlSeconds());
        client.setRefreshTokenTtlSeconds(request.refreshTokenTtlSeconds());
        client.setMaxSessionsPerUser(request.maxSessionsPerUser());
        // Per-client login/register restrictions
        client.setAllowRegister(request.allowRegister() == null || request.allowRegister());
        client.setAllowLogin(request.allowLogin() == null || request.allowLogin());
        client.setAllowedRoles(clientMapper.joinRoles(request.allowedRoles()));
        client.setRoleRestrictionMode(request.roleRestrictionMode() != null
                ? request.roleRestrictionMode()
                : RoleRestrictionMode.NONE);
        client.setAllowedAuthMethods(clientMapper.joinRoles(request.allowedAuthMethods()));
        client.setRequireMfa(Boolean.TRUE.equals(request.requireMfa()));
        client.setIpAllowlist(blankToNull(request.ipAllowlist()));
        client.setIpDenylist(blankToNull(request.ipDenylist()));
        client.setAllowedCountries(blankToNull(request.allowedCountries()));
        client.setDeniedCountries(blankToNull(request.deniedCountries()));
        client.setCaptchaRequired(Boolean.TRUE.equals(request.captchaRequired()));
        client.setNotifyNewDevice(Boolean.TRUE.equals(request.notifyNewDevice()));
        client.setNotifySuspiciousLogin(Boolean.TRUE.equals(request.notifySuspiciousLogin()));

        String token = null;
        if (requireAuth) {
            token = ClientTokens.generate();
            client.setTokenHash(ClientTokens.hash(token));
        }
        OrganisationClient saved = clientRepository.save(client);
        audit.logPersisted(LogLevel.INFO, LogCategory.CONFIG, AuthAuditService.ORG_CLIENT_CREATED, null,
                organisation.getSlug(), organisation.getId(), saved.getName());
        return toResponse(saved, token);
    }

    @Transactional
    public OrganisationClientResponse update(String platformSlug, Long organisationId, String clientKey,
                                             OrgActor requester, UpdateOrganisationClientRequest request) {
        Organisation organisation = resolve(platformSlug, organisationId, requester, true);
        OrganisationClient client = findClientEntity(organisation, clientKey);

        if (request.name() != null && !request.name().equals(client.getName())) {
            if (clientRepository.existsByOrganisationIdAndName(organisation.getId(), request.name())) {
                throw new ConflictException("A client named " + request.name()
                        + " already exists in this organisation");
            }
            client.setName(request.name());
        }

        String newToken = null;
        if (request.requireAuthentication() != null) {
            rejectForcedTypeConflict(client.getType(), request.requireAuthentication());
            boolean forced = effectiveRequireAuthentication(client.getType(), request.requireAuthentication());
            if (client.isRequireAuthentication() != forced) {
                client.setRequireAuthentication(forced);
                if (forced) {
                    newToken = ClientTokens.generate();
                    client.setTokenHash(ClientTokens.hash(newToken));
                } else {
                    client.setTokenHash(null);
                }
            }
        }

        if (request.enabled() != null) {
            client.setEnabled(request.enabled());
        }
        if (request.settings() != null) {
            client.setSettings(serializeSettings(request.settings()));
        }
        // Session overrides: negative value clears back to org default.
        if (request.accessTokenTtlSeconds() != null) {
            client.setAccessTokenTtlSeconds(request.accessTokenTtlSeconds() > 0 ? request.accessTokenTtlSeconds() : null);
        }
        if (request.refreshTokenTtlSeconds() != null) {
            client.setRefreshTokenTtlSeconds(request.refreshTokenTtlSeconds() > 0 ? request.refreshTokenTtlSeconds() : null);
        }
        if (request.maxSessionsPerUser() != null) {
            client.setMaxSessionsPerUser(request.maxSessionsPerUser() > 0 ? request.maxSessionsPerUser() : null);
        }
        // Per-client login/register restrictions
        if (request.allowRegister() != null) {
            client.setAllowRegister(request.allowRegister());
        }
        if (request.allowLogin() != null) {
            client.setAllowLogin(request.allowLogin());
        }
        if (request.allowedRoles() != null) {
            client.setAllowedRoles(clientMapper.joinRoles(request.allowedRoles()));
        }
        if (request.roleRestrictionMode() != null) {
            client.setRoleRestrictionMode(request.roleRestrictionMode());
        }
        if (request.allowedAuthMethods() != null) {
            client.setAllowedAuthMethods(clientMapper.joinRoles(request.allowedAuthMethods()));
        }
        if (request.requireMfa() != null) client.setRequireMfa(request.requireMfa());
        if (request.ipAllowlist() != null) client.setIpAllowlist(blankToNull(request.ipAllowlist()));
        if (request.ipDenylist() != null) client.setIpDenylist(blankToNull(request.ipDenylist()));
        if (request.allowedCountries() != null) client.setAllowedCountries(blankToNull(request.allowedCountries()));
        if (request.deniedCountries() != null) client.setDeniedCountries(blankToNull(request.deniedCountries()));
        if (request.captchaRequired() != null) client.setCaptchaRequired(request.captchaRequired());
        if (request.notifyNewDevice() != null) client.setNotifyNewDevice(request.notifyNewDevice());
        if (request.notifySuspiciousLogin() != null) client.setNotifySuspiciousLogin(request.notifySuspiciousLogin());
        OrganisationClient saved = clientRepository.save(client);
        invalidateClientCacheAfterCommit(client.getClientKey());
        audit.logPersisted(LogLevel.INFO, LogCategory.CONFIG, AuthAuditService.ORG_CLIENT_UPDATED, null,
                organisation.getSlug(), organisation.getId(), saved.getName());
        return toResponse(saved, newToken);
    }

    @Transactional
    public void delete(String platformSlug, Long organisationId, String clientKey, OrgActor requester) {
        Organisation organisation = resolve(platformSlug, organisationId, requester, true);
        OrganisationClient client = findClientEntity(organisation, clientKey);
        audit.logPersisted(LogLevel.INFO, LogCategory.CONFIG, AuthAuditService.ORG_CLIENT_DELETED, null,
                organisation.getSlug(), organisation.getId(), client.getName());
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
        audit.logPersisted(LogLevel.INFO, LogCategory.SECURITY, AuthAuditService.ORG_CLIENT_TOKEN_ROTATED, null,
                organisation.getSlug(), organisation.getId(), client.getName());
        return toResponse(saved, token);
    }

    // --- type rules --------------------------------------------------------

    /** The effective auth requirement for a type + requested value. */
    private static boolean effectiveRequireAuthentication(ClientType type, Boolean requested) {
        return switch (type) {
            case WEB -> false;
            case SERVER -> true;
            case ANDROID, IOS -> requested != null && requested;
        };
    }

    /** Reject an explicit value that contradicts the type's forced rule. */
    private static void rejectForcedTypeConflict(ClientType type, Boolean requested) {
        if (requested == null) {
            return;
        }
        if (type == ClientType.WEB && requested) {
            throw new BadRequestException("Web clients never require authentication");
        }
        if (type == ClientType.SERVER && !requested) {
            throw new BadRequestException("Server clients always require authentication");
        }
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

    private String serializeSettings(Map<String, String> settings) {
        if (settings == null || settings.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(settings);
        } catch (JacksonException e) {
            throw new BadRequestException("Invalid client settings");
        }
    }

    private Map<String, String> deserializeSettings(String settings) {
        if (settings == null || settings.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(settings, SETTINGS_TYPE);
        } catch (JacksonException e) {
            return Map.of();
        }
    }

    private OrganisationClientResponse toResponse(OrganisationClient client, String token) {
        OrganisationClientResponse base = clientMapper.toResponse(client);
        List<OrganisationClientLinkResponse> links = linkRepository.findByClientIdOrderByIdAsc(client.getId())
                .stream().map(link -> new OrganisationClientLinkResponse(
                        link.getId(), link.getOrigin(), link.isAllowCors(), link.isLimitSource(),
                        link.getCreatedAt())).toList();
        return new OrganisationClientResponse(
                base.clientKey(), base.name(), base.type(), base.requireAuthentication(),
                base.enabled(), deserializeSettings(client.getSettings()),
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
                links);
    }

    private static String blankToNull(String value) {
        if (value == null) return null;
        String t = value.trim();
        return t.isEmpty() ? null : t;
    }
}
