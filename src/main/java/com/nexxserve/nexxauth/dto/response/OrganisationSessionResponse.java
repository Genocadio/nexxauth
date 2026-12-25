package com.nexxserve.nexxauth.dto.response;

import org.jspecify.annotations.Nullable;

import java.time.Instant;

/**
 * A resolved session: one logical session (same IP + user-agent + session UUID)
 * that may have been through several token rotations. Shown in the console's
 * session management UI.
 */
public record OrganisationSessionResponse(
        String sessionId,
        Long userId,
        String userIdentifier,
        @Nullable String ipAddress,
        @Nullable String userAgent,
        @Nullable String clientKey,
        @Nullable String clientName,
        @Nullable String clientType,
        @Nullable String hostname,
        Instant createdAt,
        Instant lastActivityAt,
        Instant expiresAt,
        boolean active,
        int tokenCount
) {
}
