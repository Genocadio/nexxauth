package com.nexxserve.nexxauth.dto.request;

import com.nexxserve.nexxauth.entity.VerificationChannel;
import jakarta.validation.constraints.Size;

/**
 * Re-authentication required to delete your own organisation account. A stolen
 * access token alone is no longer enough: the caller must also prove they know
 * the password or can read a one-time code sent to one of their own addresses.
 */
public record DeleteOwnAccountRequest(
        @Size(max = 72, message = "Password must be at most 72 characters")
        String password,

        @Size(max = 100, message = "Verification code must be at most 100 characters")
        String verificationCode,

        /** Address to send the deletion code to when `verificationCode` is used. */
        VerificationChannel channel
) {
    public String passwordValue() {
        return password != null && !password.isBlank() ? password : null;
    }

    public String codeValue() {
        return verificationCode != null && !verificationCode.isBlank() ? verificationCode.trim() : null;
    }

    public VerificationChannel resolvedChannel() {
        return channel != null ? channel : VerificationChannel.EMAIL;
    }
}
