package com.nexxserve.nexxauth.dto.response;

import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationPurpose;

/**
 * The code a password sign-in just sent (2FA, or an address to verify at
 * sign-in): what it proves and where it went. Internal: the client gets the
 * sign-in's action token and an {@code OTP_NEEDED} / {@code VERIFY_*} step,
 * and sends the code to {@code POST /{slug}/auth/login/code}.
 */
public record LoginChallenge(VerificationPurpose purpose, VerificationChannel channel) {
}
