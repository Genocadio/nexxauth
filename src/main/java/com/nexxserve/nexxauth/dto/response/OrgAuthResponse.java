package com.nexxserve.nexxauth.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.nexxserve.nexxauth.entity.OrgUserAction;

import java.util.List;

/**
 * Returned by org register, login, refresh and the steps that finish a sign-in.
 * {@code status} says which of two shapes this is, and fields that do not
 * apply are left out:
 * <ul>
 *   <li>{@code AUTHENTICATED}: {@code accessToken} (signed with the
 *       organisation's own key, carrying roles and permissions),
 *       {@code refreshToken}, {@code tokenType} and {@code expiresInSeconds}.</li>
 *   <li>{@code ACTION_REQUIRED}: an {@code actionToken}, valid for
 *       {@code expiresInSeconds}, to send as the bearer token to the step's
 *       endpoint (verify a code, verify an address); it is not an access token.
 *       {@code actions} names the step.</li>
 * </ul>
 * {@code actions} lists what the user still has to resolve (empty when done);
 * {@code user} is left out while the account is not yet identified.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record OrgAuthResponse(
        Status status,
        String accessToken,
        String refreshToken,
        String tokenType,
        String actionToken,
        long expiresInSeconds,
        OrganisationUserResponse user,
        List<OrgUserAction> actions
) {

    public enum Status { AUTHENTICATED, ACTION_REQUIRED }

    /** A session: the user is signed in. */
    public static OrgAuthResponse authenticated(String accessToken, String refreshToken, long expiresInSeconds,
                                                OrganisationUserResponse user, List<OrgUserAction> actions) {
        return new OrgAuthResponse(Status.AUTHENTICATED, accessToken, refreshToken, "Bearer", null,
                expiresInSeconds, user, actions);
    }

    /** No session yet: a step is open, finished with {@code actionToken}. */
    public static OrgAuthResponse actionRequired(String actionToken, long expiresInSeconds,
                                                 OrganisationUserResponse user, List<OrgUserAction> actions) {
        return new OrgAuthResponse(Status.ACTION_REQUIRED, null, null, null, actionToken, expiresInSeconds, user,
                actions);
    }
}
