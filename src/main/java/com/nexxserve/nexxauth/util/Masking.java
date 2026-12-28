package com.nexxserve.nexxauth.util;

/** Email addresses and phone numbers shown in part: enough to recognise, not to read off. */
public final class Masking {

    private Masking() {
    }

    /** "ada@example.com" as "a**@example.com". */
    public static String email(String email) {
        int at = email.indexOf('@');
        if (at <= 1) {
            return email;
        }
        return email.charAt(0) + "*".repeat(Math.min(at - 1, 6)) + email.substring(at);
    }

    /** "+250788123456" as "+25*******456": the last three digits stay. */
    public static String phone(String phone) {
        if (phone.length() <= 6) {
            return phone;
        }
        int keepEnd = 3;
        int keepStart = phone.startsWith("+") ? 3 : 2;
        return phone.substring(0, keepStart) + "*".repeat(phone.length() - keepStart - keepEnd)
                + phone.substring(phone.length() - keepEnd);
    }
}
