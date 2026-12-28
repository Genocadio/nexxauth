package com.nexxserve.nexxauth.dto.response;

import org.jspecify.annotations.Nullable;

import com.nexxserve.nexxauth.entity.WebhookStatus;

import java.time.Instant;

/**
 * One webhook to the organisation's receiver and how its attempts went.
 * {@code payload} (the exact body sent) is only filled in when reading a
 * single delivery.
 */
public record WebhookDeliveryResponse(Long id, String eventId, String event,
                                      /** The endpoint it went to; null once removed, and for the deployment-wide receiver. */
                                      @Nullable Long endpointId,
                                      /** That endpoint's name, "Shared receiver", or "Removed endpoint". */
                                      String receiver,
                                      WebhookStatus status, int attempts,
                                      @Nullable String lastError, @Nullable Instant lastAttemptAt, @Nullable Instant nextAttemptAt,
                                      @Nullable Instant deliveredAt, Instant createdAt, @Nullable String payload) {
}
