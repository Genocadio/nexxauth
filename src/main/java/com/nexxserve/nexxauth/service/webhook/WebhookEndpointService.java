package com.nexxserve.nexxauth.service.webhook;

import com.nexxserve.nexxauth.dto.request.WebhookEndpointRequest;
import com.nexxserve.nexxauth.dto.response.WebhookEndpointResponse;
import com.nexxserve.nexxauth.dto.response.WebhookEndpointsResponse;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.WebhookDelivery;
import com.nexxserve.nexxauth.entity.WebhookEndpoint;
import com.nexxserve.nexxauth.entity.WebhookEventGroup;
import com.nexxserve.nexxauth.entity.WebhookStatus;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.exception.ConflictException;
import com.nexxserve.nexxauth.exception.ResourceNotFoundException;
import com.nexxserve.nexxauth.repository.WebhookDeliveryRepository;
import com.nexxserve.nexxauth.repository.WebhookEndpointRepository;
import com.nexxserve.nexxauth.security.OrgActor;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * An organisation's webhook endpoints: at most
 * {@value WebhookEndpoint#MAX_PER_ORGANISATION}, each event group sent to at most
 * {@value WebhookEndpoint#MAX_PER_GROUP} of them (turned off or not), so one
 * event is never posted more than twice. Turning one off or removing it ends
 * its pending deliveries; they can be sent again once it is back on.
 */
@Service
public class WebhookEndpointService {

    private final WebhookEndpointRepository endpoints;
    private final WebhookDeliveryRepository deliveries;
    private final AuthAuditService audit;

    public WebhookEndpointService(WebhookEndpointRepository endpoints, WebhookDeliveryRepository deliveries,
                                  AuthAuditService audit) {
        this.endpoints = endpoints;
        this.deliveries = deliveries;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public WebhookEndpointsResponse list(Organisation organisation) {
        return new WebhookEndpointsResponse(of(organisation).stream().map(WebhookEndpointService::toResponse).toList(),
                WebhookEndpoint.MAX_PER_ORGANISATION, WebhookEndpoint.MAX_PER_GROUP);
    }

    @Transactional
    public WebhookEndpointResponse create(Organisation organisation, WebhookEndpointRequest request, OrgActor actor) {
        List<WebhookEndpoint> existing = of(organisation);
        if (existing.size() >= WebhookEndpoint.MAX_PER_ORGANISATION) {
            throw new BadRequestException("An organisation can have at most " + WebhookEndpoint.MAX_PER_ORGANISATION
                    + " webhook endpoints; remove one first");
        }
        if (request.url() == null || request.url().isBlank()) {
            throw new BadRequestException("url is required");
        }
        if (request.groups() == null) {
            throw new BadRequestException("groups is required");
        }
        WebhookEndpoint endpoint = new WebhookEndpoint();
        endpoint.setOrganisation(organisation);
        endpoint.setUrl(url(existing, null, request.url()));
        endpoint.setGroups(groups(existing, null, request.groups()));
        endpoint.setName(name(request.name(), endpoint.getUrl()));
        endpoint.setEnabled(request.enabled() == null || request.enabled());
        WebhookEndpoint saved = endpoints.save(endpoint);
        log(organisation, actor, AuthAuditService.WEBHOOK_ENDPOINT_ADDED, saved);
        return toResponse(saved);
    }

    @Transactional
    public WebhookEndpointResponse update(Organisation organisation, Long id, WebhookEndpointRequest request,
                                          OrgActor actor) {
        WebhookEndpoint endpoint = find(organisation, id);
        List<WebhookEndpoint> existing = of(organisation);
        if (request.url() != null) {
            endpoint.setUrl(url(existing, endpoint, request.url()));
        }
        if (request.groups() != null) {
            endpoint.setGroups(groups(existing, endpoint, request.groups()));
        }
        if (request.name() != null) {
            endpoint.setName(name(request.name(), endpoint.getUrl()));
        }
        if (request.enabled() != null && request.enabled() != endpoint.isEnabled()) {
            endpoint.setEnabled(request.enabled());
            if (request.enabled()) {
                // A fresh start: it gets the full grace period again.
                endpoint.setFailingSince(null);
                endpoint.setDisabledReason(null);
            } else {
                endPending(endpoint, "Endpoint was turned off");
            }
        }
        WebhookEndpoint saved = endpoints.save(endpoint);
        log(organisation, actor, AuthAuditService.WEBHOOK_ENDPOINT_CHANGED, saved);
        return toResponse(saved);
    }

    @Transactional
    public void delete(Organisation organisation, Long id, OrgActor actor) {
        WebhookEndpoint endpoint = find(organisation, id);
        endPending(endpoint, "Endpoint was removed");
        log(organisation, actor, AuthAuditService.WEBHOOK_ENDPOINT_REMOVED, endpoint);
        Long endpointId = endpoint.getId();
        deliveries.detachEndpoint(endpointId);
        endpoints.deleteById(endpointId);
    }

    @Transactional(readOnly = true)
    public WebhookEndpoint find(Organisation organisation, Long id) {
        return endpoints.findByIdAndOrganisationId(id, organisation.getId())
                .orElseThrow(() -> ResourceNotFoundException.of("Webhook endpoint", id));
    }

    // --- rules -----------------------------------------------------------------

    private List<WebhookEndpoint> of(Organisation organisation) {
        return endpoints.findByOrganisationIdOrderByCreatedAtAscIdAsc(organisation.getId());
    }

    private static String url(List<WebhookEndpoint> existing, WebhookEndpoint self, String requested) {
        String url = WebhookUrls.validate(requested.trim());
        boolean taken = existing.stream()
                .anyMatch(other -> other != self && !other.getId().equals(idOf(self)) && other.getUrl().equals(url));
        if (taken) {
            throw new ConflictException("Another endpoint already uses this URL");
        }
        return url;
    }

    /** Non-empty, and no group sent to more than {@value WebhookEndpoint#MAX_PER_GROUP} endpoints. */
    private static Set<WebhookEventGroup> groups(List<WebhookEndpoint> existing, WebhookEndpoint self,
                                                 Set<WebhookEventGroup> requested) {
        if (requested.isEmpty()) {
            throw new BadRequestException("Choose at least one event group");
        }
        for (WebhookEventGroup group : requested) {
            List<String> already = existing.stream()
                    .filter(other -> !other.getId().equals(idOf(self)))
                    .filter(other -> other.getGroups().contains(group))
                    .map(WebhookEndpoint::getName)
                    .toList();
            if (already.size() >= WebhookEndpoint.MAX_PER_GROUP) {
                throw new BadRequestException(group + " events already go to " + WebhookEndpoint.MAX_PER_GROUP
                        + " endpoints (" + String.join(", ", already) + "); take them off one of those first");
            }
        }
        return EnumSet.copyOf(requested);
    }

    private static Long idOf(WebhookEndpoint endpoint) {
        return endpoint == null ? null : endpoint.getId();
    }

    private static String name(String requested, String url) {
        if (requested != null && !requested.isBlank()) {
            return requested.trim();
        }
        String host = URI.create(url).getHost();
        return host == null ? "Endpoint" : host.length() > 60 ? host.substring(0, 60) : host;
    }

    /** Pending deliveries to {@code endpoint} stop; "send again" retries them later. */
    void endPending(WebhookEndpoint endpoint, String why) {
        List<WebhookDelivery> pending = deliveries.findByEndpointIdAndStatus(endpoint.getId(), WebhookStatus.PENDING);
        for (WebhookDelivery delivery : pending) {
            delivery.setStatus(WebhookStatus.FAILED);
            delivery.setNextAttemptAt(null);
            delivery.setLastError(why);
        }
        try {
            deliveries.saveAll(pending);
        } catch (ObjectOptimisticLockingFailureException sending) {
            throw new ConflictException("A delivery to this endpoint is being sent; retry in a moment");
        }
    }

    private void log(Organisation organisation, OrgActor actor, String event, WebhookEndpoint endpoint) {
        audit.logPersisted(LogLevel.INFO, LogCategory.CONFIG, event, actor.auditName(), organisation.getSlug(),
                organisation.getId(), "endpoint=" + endpoint.getName() + " url=" + endpoint.getUrl() + " groups="
                        + endpoint.getGroups().stream().map(Enum::name).sorted().collect(Collectors.joining(","))
                        + " enabled=" + endpoint.isEnabled());
    }

    static WebhookEndpointResponse toResponse(WebhookEndpoint endpoint) {
        return new WebhookEndpointResponse(endpoint.getId(), endpoint.getName(), endpoint.getUrl(),
                EnumSet.copyOf(endpoint.getGroups()), endpoint.isEnabled(), endpoint.getCreatedAt(),
                endpoint.getFailingSince(), endpoint.getDisabledReason());
    }
}
