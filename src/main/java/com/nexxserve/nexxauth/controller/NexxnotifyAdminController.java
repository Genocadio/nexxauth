package com.nexxserve.nexxauth.controller;

import com.nexxserve.nexxauth.service.NexxbotifyClient;
import com.nexxserve.nexxauth.service.NexxbotifyProperties;
import com.nexxserve.nexxauth.service.NexxbotifyTokenSigner;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.Map;

import com.nexxserve.nexxauth.service.PlatformAccess;

@RestController
@RequestMapping("/{platformSlug}/services/nexxnotify/admin")
public class NexxnotifyAdminController {

    private final RestClient restClient;
    private final NexxbotifyProperties properties;
    private final NexxbotifyTokenSigner tokenSigner;
    private final PlatformAccess platformAccess;

    public NexxnotifyAdminController(RestClient.Builder builder, NexxbotifyProperties properties, NexxbotifyTokenSigner tokenSigner, PlatformAccess platformAccess) {
        this.platformAccess = platformAccess;
        this.properties = properties;
        this.tokenSigner = tokenSigner;
        RestClient.Builder b = builder.defaultHeaders(h -> { h.setContentType(MediaType.APPLICATION_JSON); h.setAccept(java.util.List.of(MediaType.APPLICATION_JSON)); });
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

    private void ensureConfigured(String platformSlug) {
        platformAccess.findPlatform(platformSlug);
        if (properties.getBaseUrl() == null || properties.getBaseUrl().isBlank()) {
            throw new IllegalStateException("Nexxnotify is not configured");
        }
    }

    @GetMapping("/config")
    public ResponseEntity<?> getConfig(@PathVariable String platformSlug, @RequestParam(defaultValue = "global") String scope,
                                       @RequestParam(required = false, name = "tenant_id") String tenantId) {
        ensureConfigured(platformSlug);
        try {
            RestClient.RequestHeadersSpec<?> req = restClient.get().uri(uriBuilder -> {
                uriBuilder.path("/admin/config").queryParam("scope", scope);
                if (tenantId != null && !tenantId.isBlank()) uriBuilder.queryParam("tenant_id", tenantId);
                return uriBuilder.build();
            });
            return ResponseEntity.ok(req.retrieve().body(Map.class));
        } catch (RestClientResponseException e) {
            return ResponseEntity.status(e.getStatusCode()).contentType(MediaType.APPLICATION_JSON).body(e.getResponseBodyAsString());
        }
    }

    @PutMapping("/channels/{channel}")
    public ResponseEntity<?> putChannel(@PathVariable String platformSlug, @PathVariable String channel, @RequestBody Map<String, Object> body) {
        ensureConfigured(platformSlug);
        try {
            return ResponseEntity.ok(restClient.put().uri("/admin/channels/{channel}", channel).body(body).retrieve().body(Map.class));
        } catch (RestClientResponseException e) {
            return ResponseEntity.status(e.getStatusCode()).contentType(MediaType.APPLICATION_JSON).body(e.getResponseBodyAsString());
        }
    }

    @PostMapping("/profiles")
    public ResponseEntity<?> upsertProfile(@PathVariable String platformSlug, @RequestBody Map<String, Object> body) {
        ensureConfigured(platformSlug);
        try {
            return ResponseEntity.ok(restClient.post().uri("/admin/profiles").body(body).retrieve().body(Map.class));
        } catch (RestClientResponseException e) {
            return ResponseEntity.status(e.getStatusCode()).contentType(MediaType.APPLICATION_JSON).body(e.getResponseBodyAsString());
        }
    }

    @DeleteMapping("/profiles/{id}")
    public ResponseEntity<?> deleteProfile(@PathVariable String platformSlug, @PathVariable String id,
                                           @RequestParam(defaultValue = "global") String scope,
                                           @RequestParam(required = false, name = "tenant_id") String tenantId) {
        ensureConfigured(platformSlug);
        try {
            return ResponseEntity.ok(restClient.delete().uri(uriBuilder -> {
                uriBuilder.path("/admin/profiles/{id}").queryParam("scope", scope);
                if (tenantId != null && !tenantId.isBlank()) uriBuilder.queryParam("tenant_id", tenantId);
                return uriBuilder.build(id);
            }).retrieve().body(Map.class));
        } catch (RestClientResponseException e) {
            return ResponseEntity.status(e.getStatusCode()).contentType(MediaType.APPLICATION_JSON).body(e.getResponseBodyAsString());
        }
    }

    @GetMapping("/tenants/{tenantId}/policy")
    public ResponseEntity<?> getTenantPolicy(@PathVariable String platformSlug, @PathVariable String tenantId) {
        ensureConfigured(platformSlug);
        try {
            return ResponseEntity.ok(restClient.get().uri("/admin/tenants/{tenantId}/policy", tenantId).retrieve().body(Map.class));
        } catch (RestClientResponseException e) {
            return ResponseEntity.status(e.getStatusCode()).contentType(MediaType.APPLICATION_JSON).body(e.getResponseBodyAsString());
        }
    }

    @PutMapping("/tenants/{tenantId}/policy")
    public ResponseEntity<?> putTenantPolicy(@PathVariable String platformSlug, @PathVariable String tenantId, @RequestBody Map<String, Object> body) {
        ensureConfigured(platformSlug);
        try {
            return ResponseEntity.ok(restClient.put().uri("/admin/tenants/{tenantId}/policy", tenantId).body(body).retrieve().body(Map.class));
        } catch (RestClientResponseException e) {
            return ResponseEntity.status(e.getStatusCode()).contentType(MediaType.APPLICATION_JSON).body(e.getResponseBodyAsString());
        }
    }

    @PostMapping("/test-send")
    public ResponseEntity<?> testSend(@PathVariable String platformSlug, @RequestBody Map<String, Object> body) {
        ensureConfigured(platformSlug);
        try {
            return ResponseEntity.ok(restClient.post().uri("/admin/test-send").body(body).retrieve().body(Map.class));
        } catch (RestClientResponseException e) {
            return ResponseEntity.status(e.getStatusCode()).contentType(MediaType.APPLICATION_JSON).body(e.getResponseBodyAsString());
        }
    }
}
