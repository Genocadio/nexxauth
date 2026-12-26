package com.nexxserve.nexxauth.dto.response;

/** A system owner session: a short-lived access token and no refresh token. */
public record SystemSessionResponse(String accessToken, long expiresIn, String email) {
}
