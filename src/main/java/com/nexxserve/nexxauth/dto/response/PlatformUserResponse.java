package com.nexxserve.nexxauth.dto.response;

import java.time.Instant;
import java.util.List;

/** A console account and the platforms it belongs to. */
public record PlatformUserResponse(
        Long id,
        String firstName,
        String lastName,
        String email,
        String phone,
        boolean enabled,
        List<PlatformMembershipSummary> platforms,
        Instant createdAt
) {
}
