package com.nexxserve.nexxauth.dto.request;

import com.nexxserve.nexxauth.entity.AuthType;
import com.nexxserve.nexxauth.entity.VerificationDelivery;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/**
 * Partial update of an organisation's auth config: only provided fields are
 * applied. Cross-field rules (min &lt;= max, byte bounds) are validated in the
 * service.
 */
public record UpdateOrganisationAuthConfigRequest(

        AuthType authType,

        /** When false, password authentication is disabled for the org; users
         * cannot sign in until another method is enabled. */
        Boolean passwordEnabled,

        @Min(value = 1, message = "Password minimum length must be at least 1")
        @Max(value = 72, message = "Password minimum length must be at most 72")
        Integer passwordMinLength,

        @Min(value = 1, message = "Password maximum length must be at least 1")
        @Max(value = 72, message = "Password maximum length must be at most 72")
        Integer passwordMaxLength,

        @Min(value = 0, message = "Password expiration days cannot be negative")
        @Max(value = 3650, message = "Password expiration cannot exceed 3650 days")
        Integer passwordExpirationDays,

        @Min(value = 0, message = "Password history count cannot be negative")
        @Max(value = 50, message = "Password history count must be at most 50")
        Integer passwordHistoryCount,

        /** When true, users' email addresses must be verified via an OTP or
         * magic link sent through nexxnotify. */
        Boolean emailVerificationEnabled,

        /** When true, users' phone numbers must be verified via an OTP or
         * magic link sent through nexxnotify. */
        Boolean phoneVerificationEnabled,

        /** When true, users may reset a forgotten password through a code or
         * link sent through nexxnotify. */
        Boolean passwordResetEnabled,

        /** When true, users may sign in with a one-time code sent to their
         * identifier (OTP login) instead of a password. */
        Boolean otpLoginEnabled,

        /** When true, every password login requires a second factor (OTP):
         * the server sends a code and the login completes on the challenge
         * endpoint. */
        Boolean twoFactorEnabled,

        /** Default delivery (OTP or LINK) for verification requests that do
         * not specify one. */
        VerificationDelivery verificationMode,

        /** When true, new registrations can only reach full access after
         * verifying their email (gating VERIFY_EMAIL action until verified). */
        Boolean requireEmailVerificationOnRegister,

        /** When true, new registrations can only reach full access after
         * verifying their phone (gating VERIFY_PHONE action until verified). */
        Boolean requirePhoneVerificationOnRegister,

        /** When true while enabling email verification, forces every existing
         * user with an unverified primary email to verify it at their next
         * login (sets requireEmailVerificationAtNextLogin = true and revokes
         * their active sessions). When false or omitted, verification stays
         * optional for existing accounts (normal tokens + VERIFY_EMAIL action). */
        Boolean enforceEmailVerificationForExistingUsers,

        /** When true while enabling phone verification, forces every existing
         * user with an unverified primary phone to verify it at their next
         * login (sets requirePhoneVerificationAtNextLogin = true and revokes
         * their active sessions). When false or omitted, verification stays
         * optional for existing accounts (normal tokens + VERIFY_PHONE action). */
        Boolean enforcePhoneVerificationForExistingUsers,

        /** With an enforce flag above: days before the verification blocks
         * sign-in (0 to 90, default 0). Meanwhile existing users keep their
         * sessions and see the step as REQUIRED_SOON with its deadline. */
        @jakarta.validation.constraints.Min(value = 0, message = "Grace period must be at least 0 days")
        @jakarta.validation.constraints.Max(value = 90, message = "Grace period must be at most 90 days")
        Integer verificationGraceDays,

        Boolean passwordRequireUppercase,
        Boolean passwordRequireLowercase,
        Boolean passwordRequireDigit,
        Boolean passwordRequireSymbol,
        Boolean passwordDisallowIdentifier,
        Boolean passwordBreachedCheckEnabled,

        @Size(max = 500, message = "passwordExpiryMessage must be at most 500 characters")
        String passwordExpiryMessage,

        @Size(max = 500, message = "passwordRotationMessage must be at most 500 characters")
        String passwordRotationMessage,

        /** How a requested code is tied to the IP that asked for it; DEFAULT
         * follows the server's setting. Omitted: unchanged. */
        com.nexxserve.nexxauth.entity.CodeIpBinding codeIpBinding
) {
}
