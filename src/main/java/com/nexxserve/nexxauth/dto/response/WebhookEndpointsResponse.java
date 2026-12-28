package com.nexxserve.nexxauth.dto.response;

import java.util.List;

/**
 * The organisation's webhook endpoints, oldest first, with the limits:
 * at most {@code maxEndpoints}, and each event group sent to at most
 * {@code maxPerGroup} of them.
 */
public record WebhookEndpointsResponse(List<WebhookEndpointResponse> endpoints, int maxEndpoints,
                                       int maxPerGroup) {
}
