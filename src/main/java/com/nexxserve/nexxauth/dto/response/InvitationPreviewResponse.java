package com.nexxserve.nexxauth.dto.response;

import org.jspecify.annotations.Nullable;

import com.nexxserve.nexxauth.entity.Role;

import java.time.Instant;

/** What an open invitation link is for, shown before signing in to answer it. */
public record InvitationPreviewResponse(
        String platformName,
        String platformSlug,
        String email,
        Role role,
        @Nullable String invitedBy,
        Instant expiresAt
) {
}
