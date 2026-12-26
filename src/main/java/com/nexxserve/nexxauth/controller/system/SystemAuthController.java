package com.nexxserve.nexxauth.controller.system;

import com.nexxserve.nexxauth.dto.request.SystemPasswordChangeRequest;
import com.nexxserve.nexxauth.dto.request.SystemSetupRequest;
import com.nexxserve.nexxauth.dto.request.SystemSignInRequest;
import com.nexxserve.nexxauth.dto.response.SystemSessionResponse;
import com.nexxserve.nexxauth.security.system.SystemOwnerPrincipal;
import com.nexxserve.nexxauth.service.system.SystemOwnerAuthService;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** System owner sign-in. There is no registration: the owner is created at startup. */
@RestController
@RequestMapping("/system")
public class SystemAuthController {

    private final SystemOwnerAuthService auth;

    public SystemAuthController(SystemOwnerAuthService auth) {
        this.auth = auth;
    }

    @PostMapping("/sign-in")
    public SystemSessionResponse signIn(@Valid @RequestBody SystemSignInRequest request) {
        return auth.signIn(request);
    }

    /** Sets the first password with the one-time token from the server log. */
    @PostMapping("/setup")
    public SystemSessionResponse setUp(@Valid @RequestBody SystemSetupRequest request) {
        return auth.setUp(request);
    }

    @GetMapping("/me")
    public Map<String, String> me(@AuthenticationPrincipal SystemOwnerPrincipal owner) {
        return Map.of("email", owner.email());
    }

    /** Replaces the password; every earlier owner session stops working. */
    @PostMapping("/me/password")
    public SystemSessionResponse changePassword(@AuthenticationPrincipal SystemOwnerPrincipal owner,
                                                @Valid @RequestBody SystemPasswordChangeRequest request) {
        return auth.changePassword(owner, request);
    }
}
