package com.nexxserve.nexxauth.util;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Normalizes usernames before storage and lookup so {@code Bob} and
 * {@code bob} are the same account (mirror of {@link Emails} for emails).
 * Everything is stored lowercase, keeping the per-organisation unique
 * constraint case-insensitive by construction.
 */
public final class Usernames {

    private Usernames() {
    }

    public static String normalize(String username) {
        return username == null ? null : username.trim().toLowerCase(Locale.ROOT);
    }

    private static final Pattern ALLOWED = Pattern.compile("[a-z0-9_-]+");

    /** Whether a normalized username uses only letters, digits, {@code -} and {@code _}. */
    public static boolean isValid(String normalized) {
        return normalized != null && ALLOWED.matcher(normalized).matches();
    }

    /** Whether a sign-in identifier reads as an email address. */
    public static boolean looksLikeEmail(String identifier) {
        return identifier != null && identifier.contains("@");
    }

    /** Whether a sign-in identifier reads as an international phone number:
     * {@code +...}, or {@code 00} followed by digits and separators only.
     * Phones are always stored with a country code, so other digit strings
     * (student or employee numbers, {@code 007bond}) stay usernames. */
    public static boolean looksLikePhone(String identifier) {
        if (identifier == null) {
            return false;
        }
        String trimmed = identifier.trim();
        return trimmed.startsWith("+") || trimmed.matches("00[0-9\\s\\-().]{7,}");
    }
}
