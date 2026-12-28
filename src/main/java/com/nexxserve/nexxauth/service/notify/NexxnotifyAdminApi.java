package com.nexxserve.nexxauth.service.notify;

import com.nexxserve.nexxauth.dto.request.NotifyProfileRequest;
import com.nexxserve.nexxauth.dto.request.NotifyTestSendRequest;
import com.nexxserve.nexxauth.entity.NotifyChannel;
import com.nexxserve.nexxauth.exception.ServiceUnavailableException;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

/**
 * NexxNotify's admin API, global scope only: the providers and channels every
 * platform shares. Only the system owner reaches it (see
 * {@code SystemNexxnotifyController}); platforms control their own channels
 * through {@code PlatformServicePolicy} instead. Errors from NexxNotify surface
 * as {@link org.springframework.web.client.RestClientResponseException}.
 */
@Service
public class NexxnotifyAdminApi {

    private static final String GLOBAL = "global";

    private final NexxnotifyProperties properties;
    private final RestClient restClient;

    public NexxnotifyAdminApi(RestClient.Builder builder, NexxnotifyProperties properties,
                              @Autowired(required = false) NexxnotifyTokenSigner tokenSigner) {
        this.properties = properties;
        RestClient.Builder b = builder.clone().defaultHeaders(h -> {
            h.setContentType(MediaType.APPLICATION_JSON);
            h.setAccept(List.of(MediaType.APPLICATION_JSON));
        });
        if (configured()) {
            b = b.baseUrl(properties.getBaseUrl());
        }
        this.restClient = b.requestInterceptor((request, body, execution) -> {
            if (tokenSigner != null && tokenSigner.isConfigured()) {
                String token = tokenSigner.generateToken();
                if (token != null) request.getHeaders().setBearerAuth(token);
            }
            String apiKey = properties.getApiKey();
            if (apiKey != null && !apiKey.isBlank()) request.getHeaders().set("X-Api-Key", apiKey);
            return execution.execute(request, body);
        }).build();
    }

    public boolean configured() {
        return properties.getBaseUrl() != null && !properties.getBaseUrl().isBlank();
    }

    public Map<?, ?> config() {
        return client().get().uri("/admin/config?scope=global").retrieve().body(Map.class);
    }

    /**
     * Which channels NexxNotify would send, by their effective state there
     * (switched on and backed by a provider): for one organisation, as its
     * tenant, or the global setup when {@code tenantId} is null.
     */
    public Map<NotifyChannel, Boolean> channelStates(@Nullable String tenantId) {
        Map<?, ?> config = tenantId == null
                ? config()
                : client().get().uri(u -> u.path("/admin/config").queryParam("scope", "tenant")
                        .queryParam("tenant_id", tenantId).build()).retrieve().body(Map.class);
        Map<NotifyChannel, Boolean> states = new EnumMap<>(NotifyChannel.class);
        for (NotifyChannel channel : NotifyChannel.values()) {
            states.put(channel, false);
        }
        if (config != null && config.get("channels") instanceof List<?> channels) {
            for (Object item : channels) {
                if (item instanceof Map<?, ?> m && m.get("channel") instanceof String name) {
                    for (NotifyChannel channel : NotifyChannel.values()) {
                        if (channel.apiName().equals(name)) {
                            states.put(channel, Boolean.TRUE.equals(m.get("enabled")));
                        }
                    }
                }
            }
        }
        return states;
    }

    public Map<?, ?> setChannel(NotifyChannel channel, boolean enabled) {
        return client().put().uri("/admin/channels/{channel}", channel.apiName())
                .body(Map.of("scope", GLOBAL, "enabled", enabled)).retrieve().body(Map.class);
    }

    public Map<?, ?> saveProfile(NotifyProfileRequest profile) {
        Map<String, Object> body = new HashMap<>();
        if (profile.id() != null && !profile.id().isBlank()) body.put("id", profile.id());
        body.put("scope", GLOBAL);
        body.put("channel", profile.channel().apiName());
        body.put("provider", profile.provider());
        body.put("name", profile.name());
        body.put("config", profile.config());
        body.put("enabled", profile.enabled());
        body.put("is_default", profile.isDefault());
        return client().post().uri("/admin/profiles").body(body).retrieve().body(Map.class);
    }

    public Map<?, ?> deleteProfile(String id) {
        return client().delete().uri("/admin/profiles/{id}?scope=global", id).retrieve().body(Map.class);
    }

    public Map<?, ?> testSend(NotifyTestSendRequest request) {
        Map<String, Object> body = new HashMap<>();
        body.put("channel", request.channel().apiName());
        body.put("to", request.to());
        if (request.profileId() != null && !request.profileId().isBlank()) body.put("profile_id", request.profileId());
        if (request.subject() != null) body.put("subject", request.subject());
        if (request.body() != null) body.put("body", request.body());
        return client().post().uri("/admin/test-send").body(body).retrieve().body(Map.class);
    }

    private RestClient client() {
        if (!configured()) {
            throw new ServiceUnavailableException("NexxNotify is not configured (NEXXNOTIFY_URL)");
        }
        return restClient;
    }
}
