package com.nexxserve.nexxauth.dto.response;

/** The answer to opening a verification link: the address is now verified. */
public record VerificationLinkResponse(boolean verified) {
}
