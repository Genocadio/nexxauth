package com.nexxserve.nexxauth.dto.response;

import com.nexxserve.nexxauth.entity.OrgIdentifierType;
import com.nexxserve.nexxauth.entity.SignInMethod;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * How this identifier can sign in right now, so the login screen only offers
 * what works. An unknown identifier gets the answer a typical account would,
 * so this does not tell who has an account.
 *
 * Whether a second step follows is not said here: {@code /auth/login} answers
 * {@code ACTION_REQUIRED} with an {@code actionToken} when it does, and the
 * code goes to {@code /auth/login/code}.
 *
 * @param identifierType what the identifier was taken as; send it to {@code /auth/login}
 * @param methods        the ways to sign in, best first; empty when none works
 */
public record OrgIdentifyResponse(OrgIdentifierType identifierType, List<Method> methods) {

    /**
     * One way to sign in: send {@code type} as {@code authType} to {@code POST
     * /auth/login} with the identifier. {@code PASSWORD} also takes the
     * password; {@code CODE} sends a code over {@code channel}, which goes to
     * {@code POST /auth/login/code}.
     */
    public record Method(SignInMethod type, @Nullable VerificationChannel channel) {
    }
}
