package com.nexxserve.nexxauth.dto.response;

import com.nexxserve.nexxauth.entity.WebhookStatus;

import java.time.Instant;

/**
 * One webhook to the organisation's receiver and how its attempts went.
 * {@code payload} (the exact body sent) is only filled in when reading a
 * single delivery.
 */
public record WebhookDeliveryResponse(Long id, String eventId, String event, WebhookStatus status, int attempts,
                                      String lastError, Instant lastAttemptAt, Instant nextAttemptAt,
                                      Instant deliveredAt, Instant createdAt, String payload) {
}
