package com.nexxserve.nexxauth.dto.response;

import org.jspecify.annotations.Nullable;

import com.nexxserve.nexxauth.entity.InvitationStatus;
import com.nexxserve.nexxauth.entity.Role;

import java.time.Instant;

/** An invitation as the platform's admins see it (never its token). */
public record PlatformInvitationResponse(
        Long id,
        String email,
        Role role,
        InvitationStatus status,
        @Nullable String invitedBy,
        Instant expiresAt,
        Instant createdAt
) {
}
