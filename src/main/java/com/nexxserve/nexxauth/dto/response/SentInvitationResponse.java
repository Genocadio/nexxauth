package com.nexxserve.nexxauth.dto.response;

/**
 * A newly sent (or re-sent) invitation with the secret token of its link
 * ({@code /invite/<token>}). The token is shown only here, once: share the
 * link with the invitee; only its hash is stored.
 */
public record SentInvitationResponse(PlatformInvitationResponse invitation, String token) {
}
