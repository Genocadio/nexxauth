package com.nexxserve.nexxauth.dto.response;

import com.nexxserve.nexxauth.entity.OrgIdentifierType;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.entity.VerificationDelivery;
import java.util.List;

/**
 * What an organisation's sign-in and sign-up offer, for the client asking
 * ({@code GET /{slug}/auth/options}), so a login screen can build itself
 * rather than hard-code it. Only what can work right now is offered: a
 * feature whose channel cannot send is left out.
 *
 * @param identifiers          what a user can sign in with
 * @param passwordLogin        sign-in with a password
 * @param codeLogin            sign-in with a one-time code, sent on {@code codeChannels}
 * @param registration         whether this client may register users
 * @param emailVerification    at sign-up: {@code REQUIRED} (no session until verified),
 *                             {@code OPTIONAL} (offered as a step) or {@code OFF}
 * @param phoneVerification    as {@code emailVerification}, for the phone
 * @param passwordReset        a forgotten password can be reset, by a code on
 *                             {@code passwordResetChannels}
 * @param twoFactor            every password sign-in asks for a code (the organisation or this client demands it)
 * @param captchaRequired      sign-in and sign-up need a captcha token from this client
 * @param verificationDelivery how codes are sent by default: a code to type in, or a link
 */
public record OrgAuthOptionsResponse(
        Long organisationId,
        List<OrgIdentifierType> identifiers,
        boolean passwordLogin,
        boolean codeLogin,
        List<VerificationChannel> codeChannels,
        boolean registration,
        VerificationLevel emailVerification,
        VerificationLevel phoneVerification,
        boolean passwordReset,
        List<VerificationChannel> passwordResetChannels,
        boolean twoFactor,
        boolean captchaRequired,
        VerificationDelivery verificationDelivery
) {
    public enum VerificationLevel { OFF, OPTIONAL, REQUIRED }
}
