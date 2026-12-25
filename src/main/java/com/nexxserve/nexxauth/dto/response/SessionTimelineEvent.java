package com.nexxserve.nexxauth.dto.response;

import org.jspecify.annotations.Nullable;

import java.time.Instant;

/**
 * One event in a session's refresh timeline: the creation and eventual
 * revocation/expiry of a single refresh token within a session.
 */
public record SessionTimelineEvent(
        Instant createdAt,
        Instant expiresAt,
        @Nullable Instant revokedAt,
        @Nullable Instant evictedAt,
        boolean active,
        @Nullable String clientKey,
        @Nullable String hostname
) {
}
