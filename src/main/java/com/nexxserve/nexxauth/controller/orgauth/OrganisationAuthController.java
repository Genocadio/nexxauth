package com.nexxserve.nexxauth.controller.orgauth;

import java.util.Map;
import com.nexxserve.nexxauth.dto.request.ChallengeVerifyRequest;
import com.nexxserve.nexxauth.dto.request.LogoutRequest;
import com.nexxserve.nexxauth.dto.request.OrgDeleteAccountRequest;
import com.nexxserve.nexxauth.dto.request.OrgLoginRequest;
import com.nexxserve.nexxauth.dto.request.OrgRegisterRequest;
import com.nexxserve.nexxauth.dto.request.RefreshTokenRequest;
import com.nexxserve.nexxauth.dto.response.OrgAuthResponse;
import com.nexxserve.nexxauth.service.orgauth.OrgAccountDeletionService;
import com.nexxserve.nexxauth.service.orgauth.OrgRegistrationService;
import com.nexxserve.nexxauth.service.orgauth.OrganisationAuthService;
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

    public OrganisationAuthController(OrganisationAuthService authService,
                                      OrgRegistrationService registrationService,
                                      OrgAccountDeletionService accountDeletionService,
                                      OrgAuthOptionsService optionsService) {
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

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public OrgAuthResponse register(@PathVariable String slug,
                                    @RequestHeader(value = CLIENT_ID_HEADER, required = false) String clientId,
                                    @Valid @RequestBody OrgRegisterRequest request,
                                    HttpServletRequest httpRequest) {
        return registrationService.register(slug, request, clientId, RequestInfo.of(httpRequest));
    }

    @PostMapping("/login")
    public OrgAuthResponse login(@PathVariable String slug,
                                 @RequestHeader(value = CLIENT_ID_HEADER, required = false) String clientId,
                                 @RequestHeader(value = "Authorization", required = false) String authHeader,
                                 @Valid @RequestBody OrgLoginRequest request,
                                 HttpServletRequest httpRequest) {
        return authService.login(slug, request, clientId, authHeader, RequestInfo.of(httpRequest));
    }

    @PostMapping("/challenges/verify")
    public OrgAuthResponse verifyChallenge(@PathVariable String slug,
                                           @RequestHeader(value = CLIENT_ID_HEADER, required = false) String clientId,
                                           @Valid @RequestBody ChallengeVerifyRequest request,
                                           HttpServletRequest httpRequest) {
        return authService.verifyLoginChallenge(slug, request, clientId, RequestInfo.of(httpRequest));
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
