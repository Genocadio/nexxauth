package com.nexxserve.nexxauth.controller.platform;

import com.nexxserve.nexxauth.dto.request.AuthenticatorCodeRequest;
import com.nexxserve.nexxauth.dto.request.AuthenticatorSignInRequest;
import com.nexxserve.nexxauth.dto.request.CurrentPasswordRequest;
import com.nexxserve.nexxauth.dto.response.AuthenticatorSetupResponse;
import com.nexxserve.nexxauth.dto.response.RecoveryCodesResponse;
import com.nexxserve.nexxauth.dto.request.EmailVerificationCodeRequest;
import com.nexxserve.nexxauth.dto.request.EmailVerificationResendRequest;
import com.nexxserve.nexxauth.dto.request.PlatformPasswordResetConfirmRequest;
import com.nexxserve.nexxauth.dto.request.PlatformPasswordResetRequest;
import com.nexxserve.nexxauth.dto.response.EmailVerificationPending;
import com.nexxserve.nexxauth.dto.response.PlatformAuthOptionsResponse;
import com.nexxserve.nexxauth.dto.response.PlatformSignInResponse;
import com.nexxserve.nexxauth.dto.request.ChangePasswordRequest;
import com.nexxserve.nexxauth.dto.request.PlatformTwoFactorRequest;
import com.nexxserve.nexxauth.dto.request.LoginRequest;
import com.nexxserve.nexxauth.dto.request.LogoutRequest;
import com.nexxserve.nexxauth.dto.request.RefreshTokenRequest;
import com.nexxserve.nexxauth.dto.request.RegisterRequest;
import com.nexxserve.nexxauth.dto.request.UpdateProfileRequest;
import com.nexxserve.nexxauth.dto.response.AuthResponse;
import com.nexxserve.nexxauth.dto.response.PlatformUserResponse;
import com.nexxserve.nexxauth.security.AuthenticatedUser;
import com.nexxserve.nexxauth.service.platform.AuthService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public PlatformSignInResponse register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    @PostMapping("/login")
    public PlatformSignInResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    /** What the sign-in pages offer: email verification and password reset need NexxNotify email. */
    @GetMapping("/options")
    public PlatformAuthOptionsResponse options() {
        return authService.options();
    }

    /** Finishes a sign-in waiting on email verification; answers with the session. */
    @PostMapping("/email-verification/verify")
    public AuthResponse verifyEmail(@Valid @RequestBody EmailVerificationCodeRequest request) {
        return authService.verifyEmail(request);
    }

    @PostMapping("/email-verification/resend")
    public EmailVerificationPending resendEmailVerification(
            @Valid @RequestBody EmailVerificationResendRequest request) {
        return authService.resendEmailVerification(request);
    }

    /** Emails a reset code if the account exists; always 202, so it tells no one who has an account. */
    @PostMapping("/password-reset/request")
    public ResponseEntity<Void> requestPasswordReset(@Valid @RequestBody PlatformPasswordResetRequest request) {
        authService.requestPasswordReset(request);
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/password-reset/confirm")
    public ResponseEntity<Void> confirmPasswordReset(
            @Valid @RequestBody PlatformPasswordResetConfirmRequest request) {
        authService.confirmPasswordReset(request);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/authenticator/verify")
    public AuthResponse verifyAuthenticator(@Valid @RequestBody AuthenticatorSignInRequest request) {
        return authService.verifyAuthenticator(request);
    }

    @PostMapping("/refresh")
    public AuthResponse refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return authService.refresh(request.refreshToken());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public ResponseEntity<Void> logout(@Valid @RequestBody LogoutRequest request) {
        authService.logout(request.refreshToken());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public PlatformUserResponse me(@AuthenticationPrincipal AuthenticatedUser requester) {
        return authService.me(requester);
    }

    @PatchMapping("/me")
    public PlatformUserResponse updateProfile(@AuthenticationPrincipal AuthenticatedUser requester,
                                              @Valid @RequestBody UpdateProfileRequest request) {
        return authService.updateProfile(requester, request);
    }

    /** Two-step sign-in: a code emailed at every sign-in, on top of the password. */
    @PutMapping("/me/two-factor")
    public PlatformUserResponse setTwoFactor(@AuthenticationPrincipal AuthenticatedUser requester,
                                             @Valid @RequestBody PlatformTwoFactorRequest request) {
        return authService.setTwoFactor(requester, request);
    }

    @PostMapping("/me/authenticator")
    public AuthenticatorSetupResponse setUpAuthenticator(@AuthenticationPrincipal AuthenticatedUser requester,
                                                         @Valid @RequestBody CurrentPasswordRequest request) {
        return authService.setUpAuthenticator(requester, request);
    }

    @PostMapping("/me/authenticator/confirm")
    public RecoveryCodesResponse confirmAuthenticator(@AuthenticationPrincipal AuthenticatedUser requester,
                                                      @Valid @RequestBody AuthenticatorCodeRequest request) {
        return authService.confirmAuthenticator(requester, request);
    }

    @PostMapping("/me/authenticator/recovery-codes")
    public RecoveryCodesResponse replaceRecoveryCodes(@AuthenticationPrincipal AuthenticatedUser requester,
                                                      @Valid @RequestBody CurrentPasswordRequest request) {
        return authService.replaceRecoveryCodes(requester, request);
    }

    /** A body on DELETE: the current password confirms it. */
    @PostMapping("/me/authenticator/remove")
    public PlatformUserResponse removeAuthenticator(@AuthenticationPrincipal AuthenticatedUser requester,
                                                    @Valid @RequestBody CurrentPasswordRequest request) {
        return authService.removeAuthenticator(requester, request);
    }

    @PostMapping("/me/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public ResponseEntity<Void> changePassword(@AuthenticationPrincipal AuthenticatedUser requester,
                                               @Valid @RequestBody ChangePasswordRequest request) {
        authService.changePassword(requester, request);
        return ResponseEntity.noContent().build();
    }
}
