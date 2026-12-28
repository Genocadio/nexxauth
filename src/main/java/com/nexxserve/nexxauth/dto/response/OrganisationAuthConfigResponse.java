package com.nexxserve.nexxauth.dto.response;

import org.jspecify.annotations.Nullable;

import com.nexxserve.nexxauth.entity.AuthType;
import com.nexxserve.nexxauth.entity.CodeIpBinding;
import com.nexxserve.nexxauth.entity.VerificationDelivery;

/**
 * The organisation's authentication settings: the auth type users get by
 * default, the password rules (length, expiration, history) that new
 * passwords must satisfy, and the per-org verification features (email
 * verification, phone verification, password reset, OTP login, 2FA) powered
 * by nexxnotify.
 */
public record OrganisationAuthConfigResponse(
        AuthType authType,
        boolean passwordEnabled,
        int passwordMinLength,
        int passwordMaxLength,
        int passwordExpirationDays,
        int passwordHistoryCount,
        boolean emailVerificationEnabled,
        boolean phoneVerificationEnabled,
        boolean passwordResetEnabled,
        boolean otpLoginEnabled,
        boolean twoFactorEnabled,
        VerificationDelivery verificationMode,
        boolean requireEmailVerificationOnRegister,
        boolean requirePhoneVerificationOnRegister,
        /**
         * False when the notification service (nexxnotify) is not configured
         * (NEXXNOTIFY_URL unset): the verification features in this response
         * are then locked — email/phone verification, password reset, OTP
         * login and 2FA challenges are rejected with a 400 instead of
         * delivering codes/links.
         */
        boolean verificationServiceAvailable,
        boolean passwordRequireUppercase,
        boolean passwordRequireLowercase,
        boolean passwordRequireDigit,
        boolean passwordRequireSymbol,
        boolean passwordDisallowIdentifier,
        boolean passwordBreachedCheckEnabled,
        @Nullable String passwordExpiryMessage,
        @Nullable String passwordRotationMessage,
        /** This organisation's choice; DEFAULT when it follows the server. */
        CodeIpBinding codeIpBinding,
        /** The server's setting, which DEFAULT follows. Never DEFAULT. */
        CodeIpBinding defaultCodeIpBinding
) {
}
