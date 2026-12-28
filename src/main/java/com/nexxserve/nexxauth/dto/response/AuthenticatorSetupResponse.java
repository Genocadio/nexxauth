package com.nexxserve.nexxauth.dto.response;

/**
 * A new authenticator secret: scan {@code otpauthUri} as a QR code, or type
 * {@code secret}; then confirm with a first code.
 */
public record AuthenticatorSetupResponse(String secret, String otpauthUri) {
}
