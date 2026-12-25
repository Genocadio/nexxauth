package com.nexxserve.nexxauth.dto.response;

import org.jspecify.annotations.Nullable;

import java.time.Instant;

/**
 * API response for a log entry. Sent both as a paginated REST response and
 * as an SSE event payload.
 */
public record LogEntryResponse(
        Long id,
        @Nullable Long organisationId,
        @Nullable String organisationSlug,
        String level,
        String category,
        String eventType,
        String message,
        @Nullable String actor,
        @Nullable String ip,
        @Nullable String requestId,
        @Nullable String detail,
        @Nullable String clientKey,
        @Nullable String domain,
        Instant createdAt
) {}
