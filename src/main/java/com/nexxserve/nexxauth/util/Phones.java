package com.nexxserve.nexxauth.util;

import com.google.i18n.phonenumbers.NumberParseException;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.Phonenumber;
import com.nexxserve.nexxauth.exception.BadRequestException;

/**
 * Canonical form of organisation user phone numbers: E.164
 * ({@code +250788123456}), so every spelling of one number
 * ({@code +250 788 123 456}, {@code +250-788-123-456}, {@code 00250788123456})
 * is stored and looked up as the same value. Two rows for one number meant
 * duplicate accounts, codes sent to the "other" record and split lockout
 * counters.
 *
 * <p>There is deliberately no default country: a number without a country
 * code ({@code 0788123456}) cannot be resolved, so new numbers must be given
 * in international form ({@link #requireInternational}). Lookups of such a
 * value still work against legacy rows stored that way ({@link #normalize}
 * then only strips separators).
 */
public final class Phones {

    private static final PhoneNumberUtil UTIL = PhoneNumberUtil.getInstance();
    private static final String SEPARATORS = "[\\s\\-().]";

    private Phones() {
    }

    /**
     * Canonical lookup/storage form. International numbers become E.164; a
     * value without a country code is only stripped of separators (it cannot
     * be resolved without a default country).
     */
    public static String normalize(String phone) {
        if (phone == null) {
            return null;
        }
        String stripped = phone.trim().replaceAll(SEPARATORS, "");
        if (stripped.startsWith("00") && stripped.length() > 2) {
            stripped = "+" + stripped.substring(2);
        }
        if (!stripped.startsWith("+")) {
            return stripped;
        }
        Phonenumber.PhoneNumber parsed = parse(stripped);
        return parsed != null && UTIL.isPossibleNumber(parsed)
                ? UTIL.format(parsed, PhoneNumberUtil.PhoneNumberFormat.E164)
                : stripped;
    }

    /**
     * Validates a phone number being saved for a user and returns its E.164
     * form; rejects numbers without a country code or that cannot exist.
     */
    public static String requireInternational(String phone) {
        String normalized = normalize(phone);
        Phonenumber.PhoneNumber parsed = normalized != null && normalized.startsWith("+") ? parse(normalized) : null;
        if (parsed == null || !UTIL.isPossibleNumber(parsed)) {
            throw new BadRequestException(
                    "Phone number must be in international format with a country code, e.g. +250788123456");
        }
        return UTIL.format(parsed, PhoneNumberUtil.PhoneNumberFormat.E164);
    }

    public static boolean looksLikePhone(String value) {
        if (value == null) return false;
        String trimmed = value.trim();
        return trimmed.startsWith("+") || (trimmed.length() >= 7 && trimmed.replaceAll("[\\s\\-().0-9+]", "").isEmpty());
    }

    private static Phonenumber.PhoneNumber parse(String international) {
        try {
            return UTIL.parse(international, null);
        } catch (NumberParseException e) {
            return null;
        }
    }
}
