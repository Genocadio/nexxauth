package com.nexxserve.nexxauth.dto.response;

import com.nexxserve.nexxauth.entity.Role;

import java.time.Instant;

/** A member of a platform: the account ({@code id}) and its role there. */
public record PlatformMemberResponse(
        Long id,
        String firstName,
        String lastName,
        String email,
        Role role,
        Instant joinedAt
) {
}
