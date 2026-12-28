package com.nexxserve.nexxauth.dto.response;

import com.nexxserve.nexxauth.entity.Role;
import org.jspecify.annotations.Nullable;

/**
 * A platform member as the system owner sees it; {@code enabled} is the
 * account itself, across every platform, and so is {@code twoStep}: how it
 * signs in after its password (NONE, EMAIL or AUTHENTICATOR).
 */
public record SystemPlatformMember(Long userId, String email, @Nullable String firstName,
                                   @Nullable String lastName, Role role, boolean enabled, TwoStep twoStep) {

    public enum TwoStep { NONE, EMAIL, AUTHENTICATOR }
}
