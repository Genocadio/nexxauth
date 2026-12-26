package com.nexxserve.nexxauth.dto.response;

import com.nexxserve.nexxauth.entity.Role;
import org.jspecify.annotations.Nullable;

/** A platform member as the system owner sees it; {@code enabled} is the account itself, across every platform. */
public record SystemPlatformMember(Long userId, String email, @Nullable String firstName,
                                   @Nullable String lastName, Role role, boolean enabled) {
}
