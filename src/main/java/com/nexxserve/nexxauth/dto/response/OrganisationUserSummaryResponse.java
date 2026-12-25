package com.nexxserve.nexxauth.dto.response;

/**
 * An organisation's accounts, counted in the database. The address counts
 * cover live accounts only (not deleted). "Unverified" follows the account's
 * own {@code emailVerified} / {@code phoneVerified}; the {@code ...NotRequired}
 * counts leave out accounts already asked to verify at their next login.
 */
public record OrganisationUserSummaryResponse(
        long active,
        long deactivated,
        long deleted,
        long withoutAddress,
        long emailUnverified,
        long emailUnverifiedNotRequired,
        long phoneUnverified,
        long phoneUnverifiedNotRequired) {
}
