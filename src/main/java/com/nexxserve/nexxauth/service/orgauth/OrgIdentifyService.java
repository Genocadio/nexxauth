package com.nexxserve.nexxauth.service.orgauth;

import com.nexxserve.nexxauth.dto.request.OrgIdentifyRequest;
import com.nexxserve.nexxauth.dto.response.OrgAuthOptionsResponse;
import com.nexxserve.nexxauth.dto.response.OrgIdentifyResponse;
import com.nexxserve.nexxauth.dto.response.OrgIdentifyResponse.Method;
import com.nexxserve.nexxauth.entity.OrgIdentifierType;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationClient;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.entity.SignInMethod;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.service.verification.OrgVerificationCodes;
import com.nexxserve.nexxauth.util.RequestInfo;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The first half of an identifier-first sign-in: given what someone typed,
 * the ways it can sign in right now. Built on {@link OrgAuthOptionsService}
 * (what the organisation and client offer and can send), narrowed by the
 * account: no password, no password method; the client's and roles' allowed
 * methods. A code goes to the email or phone that was typed, so {@code CODE}
 * depends only on the identifier, never on the account.
 *
 * <p>An identifier with no usable account (unknown, disabled, deleted) gets
 * what an account with a password would, so the answer does not say who has
 * an account. What can still differ is an account's own choices: no
 * password, a role's method rule. Two-step sign-in is never mentioned here:
 * it shows at {@code /auth/login}.
 */
@Service
public class OrgIdentifyService {

    private final OrgAuthGate gate;
    private final OrgAuthOptionsService optionsService;
    private final OrgUserLookup userLookup;
    private final SignInMethods methods;

    public OrgIdentifyService(OrgAuthGate gate, OrgAuthOptionsService optionsService, OrgUserLookup userLookup,
                              SignInMethods methods) {
        this.gate = gate;
        this.optionsService = optionsService;
        this.userLookup = userLookup;
        this.methods = methods;
    }

    @Transactional(readOnly = true)
    public OrgIdentifyResponse identify(String platformSlug, OrgIdentifyRequest request, String clientId,
                                        RequestInfo requestInfo) {
        OrganisationClient client = gate.client(clientId);
        gate.admit(client, OrgAuthGate.Action.LOGIN, request.captchaToken(), requestInfo);
        Organisation organisation = gate.organisation(platformSlug, client, null);
        OrgAuthOptionsResponse options = optionsService.options(organisation, client);

        String identifier = request.identifier().trim();
        OrgIdentifierType type = request.identifierType() != null ? request.identifierType() : typeOf(identifier);
        OrganisationUser user = userLookup.bySignInIdentifierOrField(organisation, identifier, type)
                .filter(u -> u.isEnabled() && !u.isDeleted())
                .orElse(null);

        // Options already applied the organisation's and the client's rules and
        // whether the channel sends; an account adds its own and its roles'.
        List<Method> found = new ArrayList<>();
        if (options.passwordLogin() && (user == null ? options.identifiers().contains(type)
                : usable(client, user, SignInMethod.PASSWORD))) {
            found.add(new Method(SignInMethod.PASSWORD, null));
        }
        VerificationChannel channel = type == OrgIdentifierType.EMAIL ? VerificationChannel.EMAIL
                : type == OrgIdentifierType.PHONE ? VerificationChannel.SMS : null;
        if (channel != null && options.codeChannels().contains(channel)
                && (user == null || usable(client, user, SignInMethod.CODE))) {
            found.add(new Method(SignInMethod.CODE, channel));
        }
        return new OrgIdentifyResponse(type, found);
    }

    private boolean usable(OrganisationClient client, OrganisationUser user, SignInMethod method) {
        return methods.accountAllows(user, method) && methods.clientAllows(client, user, method);
    }

    /** By shape, as sign-in reads it. */
    static OrgIdentifierType typeOf(String identifier) {
        if (identifier.contains("@")) {
            return OrgIdentifierType.EMAIL;
        }
        return OrgVerificationCodes.detectChannel(identifier) == VerificationChannel.SMS
                ? OrgIdentifierType.PHONE : OrgIdentifierType.USERNAME;
    }
}
