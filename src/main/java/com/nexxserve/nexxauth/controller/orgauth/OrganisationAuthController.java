package com.nexxserve.nexxauth.controller.orgauth;

import java.util.Map;
import com.nexxserve.nexxauth.dto.request.LogoutRequest;
import com.nexxserve.nexxauth.dto.request.OrgDeleteAccountRequest;
import com.nexxserve.nexxauth.dto.request.OrgLoginRequest;
import com.nexxserve.nexxauth.dto.request.OrgRegisterRequest;
import com.nexxserve.nexxauth.dto.request.RefreshTokenRequest;
import com.nexxserve.nexxauth.dto.response.OrgAuthResponse;
import com.nexxserve.nexxauth.service.orgauth.OrgAccountDeletionService;
import com.nexxserve.nexxauth.service.orgauth.OrgRegistrationService;
import com.nexxserve.nexxauth.service.orgauth.OrganisationAuthService;
import com.nexxserve.nexxauth.dto.request.OrgIdentifyRequest;
import com.nexxserve.nexxauth.dto.request.OrgSignInCodeRequest;
import com.nexxserve.nexxauth.dto.response.OrgIdentifyResponse;
import com.nexxserve.nexxauth.service.orgauth.OrgIdentifyService;
import com.nexxserve.nexxauth.util.RequestInfo;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import com.nexxserve.nexxauth.dto.response.OrgAuthOptionsResponse;
import com.nexxserve.nexxauth.service.orgauth.OrgAuthOptionsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Organisation-level authentication, independent of the platform auth flow.
 * Public endpoints (like platform auth): register and login create an org
 * session signed by the organisation's own RSA key.
 * <p>
 * When the request carries an {@code X-Client-Id} header the organisation is
 * identified through the client (the client's organisation is authoritative
 * and no {@code organisationId} is needed in the body); without the header the
 * body's {@code organisationId} is required (server-side/platform-user flows).
 */
@RestController
@RequestMapping("/{slug}/auth")
public class OrganisationAuthController {

    static final String CLIENT_ID_HEADER = "X-Client-Id";

    private final OrganisationAuthService authService;
    private final OrgRegistrationService registrationService;
    private final OrgAccountDeletionService accountDeletionService;
    private final OrgAuthOptionsService optionsService;
    private final OrgIdentifyService identifyService;

    public OrganisationAuthController(OrganisationAuthService authService,
                                      OrgRegistrationService registrationService,
                                      OrgAccountDeletionService accountDeletionService,
                                      OrgAuthOptionsService optionsService,
                                      OrgIdentifyService identifyService) {
        this.identifyService = identifyService;
        this.optionsService = optionsService;
        this.authService = authService;
        this.registrationService = registrationService;
        this.accountDeletionService = accountDeletionService;
    }

    /**
     * What sign-in and sign-up offer for this client, so a login screen can
     * build itself. Public; send {@code X-Client-Id} (or, from the console
     * portal only, {@code organisationId}).
     */
    @GetMapping("/options")
    public OrgAuthOptionsResponse options(@PathVariable String slug,
                                          @RequestHeader(value = CLIENT_ID_HEADER, required = false) String clientId,
                                          @RequestParam(required = false) Long organisationId) {
        return optionsService.options(slug, clientId, organisationId);
    }

    /**
     * Identifier first: how this identifier can sign in right now (password,
     * a code by email or SMS, and whether a password needs a second step).
     * Optional: {@code /login} works without it. Rate limited like sign-in.
     */
    @PostMapping("/identify")
    public OrgIdentifyResponse identify(@PathVariable String slug,
                                        @RequestHeader(value = CLIENT_ID_HEADER, required = false) String clientId,
                                        @Valid @RequestBody OrgIdentifyRequest request,
                                        HttpServletRequest httpRequest) {
        return identifyService.identify(slug, request, clientId, RequestInfo.of(httpRequest));
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public OrgAuthResponse register(@PathVariable String slug,
                                    @RequestHeader(value = CLIENT_ID_HEADER, required = false) String clientId,
                                    @Valid @RequestBody OrgRegisterRequest request,
                                    HttpServletRequest httpRequest) {
        return registrationService.register(slug, request, clientId, RequestInfo.of(httpRequest));
    }

    /**
     * Starts a sign-in: with a password, or {@code "authType": "CODE"} to send
     * a code. Answers a session, or {@code ACTION_REQUIRED} with an
     * {@code actionToken} and the steps (a code goes to {@code /login/code}).
     */
    @PostMapping("/login")
    public OrgAuthResponse login(@PathVariable String slug,
                                 @RequestHeader(value = CLIENT_ID_HEADER, required = false) String clientId,
                                 @Valid @RequestBody OrgLoginRequest request,
                                 HttpServletRequest httpRequest) {
        return authService.login(slug, request, clientId, RequestInfo.of(httpRequest));
    }

    /**
     * The one place to send a code during sign-in: a passwordless code, a
     * two-step code, or the code that verifies an address at sign-in. The
     * {@code actionToken} of the response that sent it goes as
     * {@code Authorization: Bearer}. Answers like {@code /login}: a session,
     * or the next step.
     */
    @PostMapping("/login/code")
    public OrgAuthResponse loginCode(@PathVariable String slug,
                                     @RequestHeader(value = CLIENT_ID_HEADER, required = false) String clientId,
                                     @RequestHeader(value = "Authorization", required = false) String authHeader,
                                     @Valid @RequestBody OrgSignInCodeRequest request,
                                     HttpServletRequest httpRequest) {
        return authService.signInWithCode(slug, request, clientId, authHeader, RequestInfo.of(httpRequest));
    }

    /**
     * A new code for the sign-in of this {@code actionToken} (sent as
     * {@code Authorization: Bearer}), answered with a new token: send the new
     * code with the new token. The wait between two codes applies.
     */
    @PostMapping("/login/code/resend")
    public OrgAuthResponse resendLoginCode(@PathVariable String slug,
                                           @RequestHeader(value = CLIENT_ID_HEADER, required = false) String clientId,
                                           @RequestHeader(value = "Authorization", required = false) String authHeader) {
        return authService.resendSignInCode(slug, clientId, authHeader);
    }

    @PostMapping("/refresh")
    public OrgAuthResponse refresh(@PathVariable String slug,
                                   @Valid @RequestBody RefreshTokenRequest request,
                                   HttpServletRequest httpRequest) {
        return authService.refresh(slug, request.refreshToken(), RequestInfo.of(httpRequest));
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public ResponseEntity<Void> logout(@PathVariable String slug,
                                       @Valid @RequestBody LogoutRequest request) {
        authService.logout(slug, request.refreshToken());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/delete-account")
    public ResponseEntity<Map<String, Object>> deleteAccount(
            @PathVariable String slug,
            @RequestHeader(value = CLIENT_ID_HEADER, required = false) String clientId,
            @Valid @RequestBody OrgDeleteAccountRequest request,
            HttpServletRequest httpRequest) {
        accountDeletionService.deleteAccount(slug, request, clientId);
        return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "Account successfully deleted. Your data will be permanently removed in 30 days."
        ));
    }

}
