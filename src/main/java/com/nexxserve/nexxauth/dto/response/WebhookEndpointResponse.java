package com.nexxserve.nexxauth.dto.response;

import com.nexxserve.nexxauth.entity.WebhookEventGroup;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Set;

/** One of the organisation's webhook endpoints and the event groups it gets. */
public record WebhookEndpointResponse(Long id, String name, String url, Set<WebhookEventGroup> groups,
                                      boolean enabled, Instant createdAt,
                                      /** Since when every delivery has failed; null while it works. */
                                      @Nullable Instant failingSince,
                                      /** Why it was turned off automatically, until it is turned back on. */
                                      @Nullable String disabledReason) {
}
