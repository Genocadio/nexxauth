package com.nexxserve.nexxauth.service.notify;

import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.VerificationPurpose;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The words of each email and SMS NexxAuth sends for an organisation, by what
 * it is for. They reach nexxnotify as variables of the organisation's flow,
 * whose default template is just placeholders for them, so every purpose says
 * what it is: a sign-in code is not a password reset. A template the
 * organisation edited can use the same variables.
 *
 * <p>Variables: {@code subject}, {@code title}, {@code intro}, {@code footer},
 * {@code message} (the whole email as text), {@code sms}, {@code action_html}
 * (the code box or the link button, HTML), {@code code} or {@code link},
 * {@code expires_minutes}, {@code organisation} and {@code purpose}. Text
 * variables are plain; HTML ones are escaped here, as nexxnotify inserts
 * values as they are.
 */
public final class AuthMessages {

    /** What a message is for: more precise than the code's purpose (a deletion code is stored as a sign-in code). */
    public enum Kind {
        SIGN_IN, TWO_STEP, VERIFY_EMAIL, VERIFY_PHONE, PASSWORD_RESET, DELETE_ACCOUNT;

        public static Kind of(VerificationPurpose purpose) {
            return switch (purpose) {
                case LOGIN_OTP -> SIGN_IN;
                case TWO_FACTOR -> TWO_STEP;
                case EMAIL_VERIFICATION -> VERIFY_EMAIL;
                case PHONE_VERIFICATION -> VERIFY_PHONE;
                case PASSWORD_RESET -> PASSWORD_RESET;
            };
        }
    }

    /** The default email subject: the variable. */
    public static final String SUBJECT_TEMPLATE = "{{subject}}";
    /** The default email text body. */
    public static final String TEXT_TEMPLATE = "{{message}}";
    /** The default SMS. */
    public static final String SMS_TEMPLATE = "{{sms}}";
    /** The default email HTML: a plain card around the variables. */
    public static final String HTML_TEMPLATE =
            "<div style=\"font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Helvetica, Arial, sans-serif;"
            + " max-width: 560px; margin: 0 auto; padding: 32px 24px; background-color: #ffffff; border-radius: 8px;"
            + " border: 1px solid #e2e8f0;\">\n"
            + "  <h2 style=\"color: #0f172a; margin-top: 0; font-size: 20px; font-weight: 600;\">{{title}}</h2>\n"
            + "  <p style=\"color: #475569; font-size: 15px; line-height: 1.5;\">{{intro}}</p>\n"
            + "  {{action_html}}\n"
            + "  <p style=\"color: #64748b; font-size: 13px; line-height: 1.5;\">{{footer}}</p>\n"
            + "</div>";

    private AuthMessages() {
    }

    /**
     * The variables of one message. Exactly one of {@code code} and
     * {@code link} is set: what the person types, or the link they open.
     */
    public static Map<String, Object> variables(Organisation organisation, Kind kind, String code, String link,
                                                Duration ttl) {
        String org = NexxnotifyClient.displayName(organisation);
        long minutes = Math.max(1, ttl.toMinutes());
        boolean byLink = link != null;
        Words words = words(kind, org, byLink);
        String expiry = byLink
                ? "The link works once and expires in " + minutes + " minutes."
                : "The code expires in " + minutes + " minutes.";

        Map<String, Object> variables = new LinkedHashMap<>();
        variables.put("purpose", kind.name());
        variables.put("organisation", org);
        variables.put("expires_minutes", minutes);
        variables.put("subject", words.subject());
        variables.put("title", escape(words.title()));
        variables.put("intro", escape(words.intro()));
        variables.put("footer", escape(expiry + " " + words.footer()));
        if (byLink) {
            variables.put("link", link);
            variables.put("action_html", "<p style=\"margin: 24px 0;\"><a href=\"" + escape(link)
                    + "\" style=\"display: inline-block; background-color: #0f172a; color: #ffffff; padding: 12px 20px;"
                    + " border-radius: 6px; text-decoration: none; font-weight: 600;\">" + escape(words.button())
                    + "</a></p><p style=\"color: #64748b; font-size: 12px; word-break: break-all;\">" + escape(link)
                    + "</p>");
            variables.put("message", words.intro() + "\n\n" + link + "\n\n" + expiry + " " + words.footer());
            variables.put("sms", org + ": " + words.smsLead() + " " + link);
        } else {
            variables.put("code", code);
            variables.put("action_html", "<div style=\"background-color: #f1f5f9; border-radius: 6px; padding: 16px 24px;"
                    + " text-align: center; margin: 24px 0;\"><span style=\"font-family: monospace; font-size: 32px;"
                    + " font-weight: 700; letter-spacing: 6px; color: #0f172a;\">" + escape(code) + "</span></div>");
            variables.put("message", words.intro() + "\n\n" + code + "\n\n" + expiry + " " + words.footer());
            variables.put("sms", org + ": " + code + " " + words.smsCode() + " Expires in " + minutes
                    + " min. Never share it.");
        }
        return variables;
    }

    private record Words(String subject, String title, String intro, String footer, String button, String smsLead,
                         String smsCode) {
    }

    private static Words words(Kind kind, String org, boolean byLink) {
        String ignore = "If you did not ask for this, you can ignore this message.";
        return switch (kind) {
            case SIGN_IN -> new Words("Your " + org + " sign-in code", "Sign in to " + org,
                    byLink ? "Open this link to sign in to " + org + "." : "Enter this code to sign in to " + org + ".",
                    "If you did not try to sign in, ignore this message. Never share this code: " + org
                            + " will never ask you for it.",
                    "Sign in", "sign in with", "is your sign-in code.");
            case TWO_STEP -> new Words("Your " + org + " sign-in code", "Finish signing in to " + org,
                    "Your password was just entered for your " + org + " account. Enter this code to finish signing in.",
                    "If this was not you, someone knows your password: change it now. Never share this code.",
                    "Finish signing in", "finish signing in with", "is your sign-in code.");
            case VERIFY_EMAIL -> new Words("Confirm your email for " + org, "Confirm your email",
                    byLink ? "Open this link to confirm this email address for your " + org + " account."
                            : "Enter this code to confirm this email address for your " + org + " account.",
                    ignore, "Confirm my email", "confirm your email:", "confirms your email.");
            case VERIFY_PHONE -> new Words("Confirm your phone number for " + org, "Confirm your phone number",
                    byLink ? "Open this link to confirm this phone number for your " + org + " account."
                            : "Enter this code to confirm this phone number for your " + org + " account.",
                    ignore, "Confirm my phone number", "confirm your phone number:", "confirms your phone number.");
            case PASSWORD_RESET -> new Words("Reset your " + org + " password", "Reset your password",
                    byLink ? "Open this link to choose a new password for your " + org + " account."
                            : "Enter this code to choose a new password for your " + org + " account.",
                    "If you did not ask to reset your password, ignore this message: your password stays the same.",
                    "Choose a new password", "reset your password:", "resets your password.");
            case DELETE_ACCOUNT -> new Words("Confirm deleting your " + org + " account", "Delete your account",
                    "Enter this code to confirm that you want to delete your " + org
                            + " account. This cannot be undone.",
                    "If you did not ask for this, change your password now.",
                    "Delete my account", "confirm deleting your account:", "confirms deleting your account.");
        };
    }

    static String escape(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (char c : text.toCharArray()) {
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }
}
