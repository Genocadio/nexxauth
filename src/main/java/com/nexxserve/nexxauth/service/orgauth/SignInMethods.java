package com.nexxserve.nexxauth.service.orgauth;

import com.nexxserve.nexxauth.entity.AuthType;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationAuthConfig;
import com.nexxserve.nexxauth.entity.OrganisationClient;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.SignInMethod;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * The one answer to "can this be used to sign in?". Options, identify,
 * password sign-in, code sign-in and registration all ask here, so what is
 * offered and what is accepted cannot drift apart. Three layers, each a
 * method, all of which must say yes:
 * <ol>
 *   <li>{@link #enabled}: the organisation turned the method on (and, for a
 *       code, sign-in on that channel);</li>
 *   <li>{@link #clientAllows}: the client and, once known, the user's roles
 *       allow it;</li>
 *   <li>{@link #accountAllows}: the account's own settings.</li>
 * </ol>
 * Whether a channel can send right now is not a rule of the method: options
 * and identify add it, as only they promise a code will arrive.
 */
@Component
public class SignInMethods {

    private final AuthRiskService authRiskService;

    public SignInMethods(AuthRiskService authRiskService) {
        this.authRiskService = authRiskService;
    }

    /** The organisation has the method on; for a code, on {@code channel} when one is given. */
    public boolean enabled(Organisation organisation, OrganisationAuthConfig config, SignInMethod method,
                           @Nullable VerificationChannel channel) {
        return switch (method) {
            case PASSWORD -> config.isPasswordEnabled();
            case CODE -> config.isOtpLoginEnabled() && (channel == null
                    || (channel == VerificationChannel.EMAIL ? organisation.isEmailCanLogin()
                    : organisation.isPhoneCanLogin()));
        };
    }

    /** The client's and, when {@code user} is given, its roles' allowed methods include it. */
    public boolean clientAllows(@Nullable OrganisationClient client, @Nullable OrganisationUser user,
                                SignInMethod method) {
        return authRiskService.methodAllowed(client, user, method);
    }

    /** As {@link #clientAllows}, failing with the reason (400) when not. */
    public void requireClientAllows(@Nullable OrganisationClient client, @Nullable OrganisationUser user,
                                    SignInMethod method) {
        authRiskService.enforceAllowedAuthMethod(client, user, method);
    }

    /** The account's own settings: its login method and, for a password, that it has one. */
    public boolean accountAllows(OrganisationUser user, SignInMethod method) {
        var own = user.getLoginMethod();
        return switch (method) {
            case PASSWORD -> user.getPasswordHash() != null && user.getAuthType() == AuthType.PASSWORD
                    && (own == null || own.allowsPassword());
            case CODE -> own == null || own.allowsOtp();
        };
    }
}
