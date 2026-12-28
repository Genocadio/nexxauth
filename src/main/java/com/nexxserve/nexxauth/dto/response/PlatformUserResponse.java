package com.nexxserve.nexxauth.dto.response;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;

/** A console account and the platforms it belongs to. */
public record PlatformUserResponse(
        Long id,
        String firstName,
        String lastName,
        String email,
        @Nullable String phone,
        boolean enabled,
        List<PlatformMembershipSummary> platforms,
        Instant createdAt,
        /** Every sign-in also needs a code emailed to the account. */
        boolean twoFactorEnabled,
        /** Sign-in asks for a code from an authenticator app (instead of an emailed one). */
        boolean authenticatorEnabled,
        /** Unused recovery codes for the authenticator app. */
        int recoveryCodesLeft,
        /** A platform where this account is a super user requires two-step sign-in: it cannot be turned off. */
        boolean twoStepRequired
) {
}
