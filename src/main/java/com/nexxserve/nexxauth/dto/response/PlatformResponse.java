package com.nexxserve.nexxauth.dto.response;

import org.jspecify.annotations.Nullable;

import java.time.Instant;

public record PlatformResponse(
        Long id,
        String name,
        String slug,
        long userCount,
        @Nullable String apiBaseUrl,
        Instant createdAt
) {
}
