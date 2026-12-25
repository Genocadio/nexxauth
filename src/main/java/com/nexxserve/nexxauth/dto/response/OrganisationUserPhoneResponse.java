package com.nexxserve.nexxauth.dto.response;

import org.jspecify.annotations.Nullable;

import java.time.Instant;

public record OrganisationUserPhoneResponse(
        Long id,
        String phone,
        boolean isPrimary,
        boolean verified,
        @Nullable Instant verifiedAt,
        Instant createdAt
) {
}
