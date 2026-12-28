package com.nexxserve.nexxauth.dto.request;

import com.nexxserve.nexxauth.entity.UserLoginMethod;
import org.jspecify.annotations.Nullable;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;

import java.util.Map;
import java.util.Set;

/**
 * Partial update of an organisation user: only provided fields are applied.
 * {@code username}/{@code email} may be passed as empty strings to clear them;
 * {@code roleIds} replaces the whole role set (empty clears all roles);
 * {@code password} resets the password subject to the org's password rules
 * (empty string clears the password hash; pair it with {@code loginMethod} of
 * OTP to keep the user able to sign in with a one-time code).
 */
public record UpdateOrganisationUserRequest(

        @Size(min = 1, max = 100, message = "First name must be between 1 and 100 characters")
        String firstName,

        /** Optional; pass "" to clear, omit to keep. */
        @Size(max = 100, message = "Last name must be at most 100 characters")
        String lastName,

        @Size(max = 100, message = "Username must be at most 100 characters")
        String username,

        @Email(message = "Email must be valid")
        @Size(max = 255, message = "Email must be at most 255 characters")
        String email,

        @Size(max = 30, message = "Phone must be at most 30 characters")
        String phone,

        Boolean enabled,

        /** Which credentials this user may sign in with. OTP keeps the user able
         * to log in after their password is removed; PASSWORD_OR_OTP accepts
         * either. Omit to keep the current method. */
        UserLoginMethod loginMethod,

        Set<Long> roleIds,

        /** Optional password reset: validated against the org's password rules
         * (length + reuse history). A user created without a password can be
         * given one here; set {@code ""} to clear the auth and disable login. */
        @Size(max = 72, message = "Password must be at most 72 characters")
        String password,

        /** When true, forces the user to change their password at next login
         * (CHANGE_PASSWORD action, gated session) and revokes existing
         * sessions; when false, clears any pending forced change. */
        Boolean temporaryPassword,

        /** When true, the user's next password login does not complete until
         * their email is verified: a one-time code is sent and the login
         * resumes on the challenge endpoint, stamping the email verified. */
        Boolean requireEmailVerificationAtNextLogin,

        /** When true, the user's next password login does not complete until
         * their phone is verified (same challenge flow). */
        Boolean requirePhoneVerificationAtNextLogin,

        /** Only {@code false}: turns off the user's own two-step sign-in, for a
         * user who lost the address its codes go to. Only the user can turn it on. */
        @Nullable Boolean twoFactorEnabled,

        /** Optional user-field values: partial, only the keys present are
         * touched. A null or blank value removes the field from the user;
         * values are validated against each field's type and login-enabled
         * fields must stay unique per org. */
        @Size(max = 100, message = "Metadata must contain at most 100 entries")
        Map<String, String> metadata
) {
}
