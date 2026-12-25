package com.nexxserve.nexxauth.dto.response;

import org.jspecify.annotations.Nullable;

import java.time.Instant;

public record OrganisationUserEmailResponse(
        Long id,
        String email,
        boolean isPrimary,
        boolean verified,
        @Nullable Instant verifiedAt,
        Instant createdAt
) {
}
