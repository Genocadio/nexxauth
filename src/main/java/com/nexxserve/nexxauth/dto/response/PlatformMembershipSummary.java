package com.nexxserve.nexxauth.dto.response;

import com.nexxserve.nexxauth.entity.Role;

/** A platform the account belongs to, with its role there. */
public record PlatformMembershipSummary(Long id, String name, String slug, Role role) {
}
