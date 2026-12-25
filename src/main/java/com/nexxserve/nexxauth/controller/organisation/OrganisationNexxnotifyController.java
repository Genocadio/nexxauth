package com.nexxserve.nexxauth.controller.organisation;

import java.util.List;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.Platform;
import com.nexxserve.nexxauth.service.notify.NexxnotifyProperties;
import com.nexxserve.nexxauth.service.notify.NexxnotifyTokenSigner;
import com.nexxserve.nexxauth.service.organisation.OrganisationAccess;
import com.nexxserve.nexxauth.service.platform.PlatformAccess;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.Map;

@RestController
@RequestMapping("/{platformSlug}/organisations/{organisationId}/nexxnotify")
public class OrganisationNexxnotifyController {

    private final PlatformAccess platformAccess;
    private final OrganisationAccess organisationAccess;
    private final RestClient restClient;
    private final NexxnotifyProperties properties;
    private final NexxnotifyTokenSigner tokenSigner;

    public OrganisationNexxnotifyController(PlatformAccess platformAccess, OrganisationAccess organisationAccess,
                                           RestClient.Builder builder,
                                           NexxnotifyProperties properties, NexxnotifyTokenSigner tokenSigner) {
        this.platformAccess = platformAccess;
        this.organisationAccess = organisationAccess;
        this.properties = properties;
        this.tokenSigner = tokenSigner;
        RestClient.Builder b = builder.defaultHeaders(h -> { h.setContentType(MediaType.APPLICATION_JSON); h.setAccept(List.of(MediaType.APPLICATION_JSON)); });
        if (properties.getBaseUrl() != null && !properties.getBaseUrl().isBlank()) b = b.baseUrl(properties.getBaseUrl());
        this.restClient = b.requestInterceptor((request, body, execution) -> {
            if (this.tokenSigner != null && this.tokenSigner.isConfigured()) {
                String token = this.tokenSigner.generateToken();
                if (token != null) request.getHeaders().setBearerAuth(token);
            }
            if (properties.getApiKey() != null && !properties.getApiKey().isBlank()) request.getHeaders().set("X-Api-Key", properties.getApiKey());
            return execution.execute(request, body);
        }).build();
    }

    private void ensureConfigured() {
        if (properties.getBaseUrl() == null || properties.getBaseUrl().isBlank()) {
            throw new IllegalStateException("Nexxnotify is not configured");
        }
    }

    private Organisation org(String platformSlug, Long organisationId) {
        Platform platform = platformAccess.findPlatform(platformSlug);
        return organisationAccess.findOrganisationById(platform, organisationId);
    }

    @PreAuthorize("@platformAccess.canManageOrganisation(#principal, #platformSlug, #organisationId)")
    @GetMapping("/config")
    public ResponseEntity<?> getConfig(@AuthenticationPrincipal Object principal,
                                       @PathVariable String platformSlug,
                                       @PathVariable Long organisationId) {
        Organisation org = org(platformSlug, organisationId);
        ensureConfigured();
        try {
            return ResponseEntity.ok(restClient.get().uri(uriBuilder -> uriBuilder.path("/admin/config").queryParam("scope","tenant").queryParam("tenant_id", String.valueOf(org.getId())).build()).retrieve().body(Map.class));
        } catch (RestClientResponseException e) {
            return ResponseEntity.status(e.getStatusCode()).contentType(MediaType.APPLICATION_JSON).body(e.getResponseBodyAsString());
        }
    }

    @PreAuthorize("@platformAccess.canManageOrganisation(#principal, #platformSlug, #organisationId)")
    @PutMapping("/channels/{channel}")
    public ResponseEntity<?> putChannel(@AuthenticationPrincipal Object principal,
                                        @PathVariable String platformSlug,
                                        @PathVariable Long organisationId,
                                        @PathVariable String channel,
                                        @RequestBody Map<String, Object> body) {
        Organisation org = org(platformSlug, organisationId);
        ensureConfigured();
        body.put("scope", "tenant");
        body.put("tenant_id", String.valueOf(org.getId()));
        try {
            return ResponseEntity.ok(restClient.put().uri("/admin/channels/{channel}", channel).body(body).retrieve().body(Map.class));
        } catch (RestClientResponseException e) {
            return ResponseEntity.status(e.getStatusCode()).contentType(MediaType.APPLICATION_JSON).body(e.getResponseBodyAsString());
        }
    }

    @PreAuthorize("@platformAccess.canManageOrganisation(#principal, #platformSlug, #organisationId)")
    @PostMapping("/profiles")
    public ResponseEntity<?> upsertProfile(@AuthenticationPrincipal Object principal,
                                           @PathVariable String platformSlug,
                                           @PathVariable Long organisationId,
                                           @RequestBody Map<String, Object> body) {
        Organisation org = org(platformSlug, organisationId);
        ensureConfigured();
        body.put("scope", "tenant");
        body.put("tenant_id", String.valueOf(org.getId()));
        try {
            return ResponseEntity.ok(restClient.post().uri("/admin/profiles").body(body).retrieve().body(Map.class));
        } catch (RestClientResponseException e) {
            return ResponseEntity.status(e.getStatusCode()).contentType(MediaType.APPLICATION_JSON).body(e.getResponseBodyAsString());
        }
    }

    @PreAuthorize("@platformAccess.canManageOrganisation(#principal, #platformSlug, #organisationId)")
    @DeleteMapping("/profiles/{id}")
    public ResponseEntity<?> deleteProfile(@AuthenticationPrincipal Object principal,
                                           @PathVariable String platformSlug,
                                           @PathVariable Long organisationId,
                                           @PathVariable String id) {
        Organisation org = org(platformSlug, organisationId);
        ensureConfigured();
        try {
            return ResponseEntity.ok(restClient.delete().uri(uriBuilder -> uriBuilder.path("/admin/profiles/{id}").queryParam("scope","tenant").queryParam("tenant_id", String.valueOf(org.getId())).build(id)).retrieve().body(Map.class));
        } catch (RestClientResponseException e) {
            return ResponseEntity.status(e.getStatusCode()).contentType(MediaType.APPLICATION_JSON).body(e.getResponseBodyAsString());
        }
    }

    @PreAuthorize("@platformAccess.canManageOrganisation(#principal, #platformSlug, #organisationId)")
    @GetMapping("/policy")
    public ResponseEntity<?> getPolicy(@AuthenticationPrincipal Object principal,
                                       @PathVariable String platformSlug,
                                       @PathVariable Long organisationId) {
        Organisation org = org(platformSlug, organisationId);
        ensureConfigured();
        try {
            return ResponseEntity.ok(restClient.get().uri("/admin/tenants/{tenantId}/policy", String.valueOf(org.getId())).retrieve().body(Map.class));
        } catch (RestClientResponseException e) {
            return ResponseEntity.status(e.getStatusCode()).contentType(MediaType.APPLICATION_JSON).body(e.getResponseBodyAsString());
        }
    }
}
