package com.nexxserve.nexxauth.service.orguser;

import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.util.Emails;
import com.nexxserve.nexxauth.util.Phones;
import com.nexxserve.nexxauth.util.Usernames;

/**
 * Cleaning of user-supplied organisation-user fields, shared by
 * self-registration and admin user management so both store identifiers the
 * same way. Each returns {@code null} for "not given".
 */
public final class OrgUserInput {

    private OrgUserInput() {
    }

    public static String name(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public static String email(String value) {
        if (value == null) return null;
        String normalized = Emails.normalize(value);
        return normalized.isBlank() ? null : normalized;
    }

    /**
     * A username being saved, lowercased: letters, digits, {@code -} and
     * {@code _} only, like a variable name. That keeps it from reading as an
     * email address or {@code +} phone number (sign-in identifiers are told
     * apart by their shape); an all-digit {@code 00...} international number
     * is refused for the same reason.
     */
    public static String username(String value) {
        if (value == null) return null;
        String normalized = Usernames.normalize(value);
        if (normalized.isEmpty()) return null;
        if (!Usernames.isValid(normalized)) {
            throw new BadRequestException("A username may contain only letters, digits, '-' and '_'");
        }
        if (Usernames.looksLikePhone(normalized)) {
            throw new BadRequestException("A username cannot look like a phone number");
        }
        return normalized;
    }

    /** Blank means none; anything else must be international and is stored as E.164. */
    public static String phone(String value) {
        if (value == null || value.isBlank()) return null;
        return Phones.requireInternational(value);
    }

    /** How the user is named in audit lines: username, else email, else phone. */
    public static String auditName(OrganisationUser user) {
        return user.getUsername() != null ? user.getUsername()
                : user.getPrimaryEmail() != null ? user.getPrimaryEmail()
                : user.getPrimaryPhone() != null ? user.getPrimaryPhone() : "unknown";
    }

    /** The identifier put in a pending-step token: email, else phone, else username. */
    public static String contactIdentifier(OrganisationUser user) {
        return user.getPrimaryEmail() != null ? user.getPrimaryEmail()
                : user.getPrimaryPhone() != null ? user.getPrimaryPhone() : user.getUsername();
    }
}
