import { get, patch, post, put } from "@/lib/api-client";
import { endpoints } from "@/lib/endpoints";
import type {
  AuthResponse,
  EmailVerificationPending,
  PlatformAuthOptionsResponse,
  PlatformSignInResponse,
  PlatformUserResponse,
} from "@/types/api";
import type {
  ChangePasswordRequest,
  EmailVerificationCodeRequest,
  EmailVerificationResendRequest,
  PlatformPasswordResetConfirmRequest,
  PlatformPasswordResetRequest,
  LoginRequest,
  LogoutRequest,
  RefreshTokenRequest,
  RegisterRequest,
  UpdateProfileRequest,
  PlatformTwoFactorRequest,
} from "@/types/requests";

/**
 * Platform auth endpoints. Login/register/refresh/logout are public (auth is
 * established by their response); /me and the profile endpoints require the
 * platform session.
 */
export const authApi = {
  register: (body: RegisterRequest) => post<PlatformSignInResponse>(endpoints.platformAuth.register, body),
  login: (body: LoginRequest) => post<PlatformSignInResponse>(endpoints.platformAuth.login, body),
  options: () => get<PlatformAuthOptionsResponse>(endpoints.platformAuth.options),
  verifyEmail: (body: EmailVerificationCodeRequest) => post<AuthResponse>(endpoints.platformAuth.verifyEmail, body),
  resendEmailVerification: (body: EmailVerificationResendRequest) =>
    post<EmailVerificationPending>(endpoints.platformAuth.resendEmailVerification, body),
  requestPasswordReset: (body: PlatformPasswordResetRequest) =>
    post<void>(endpoints.platformAuth.passwordResetRequest, body),
  confirmPasswordReset: (body: PlatformPasswordResetConfirmRequest) =>
    post<void>(endpoints.platformAuth.passwordResetConfirm, body),
  refresh: (body: RefreshTokenRequest) => post<AuthResponse>(endpoints.platformAuth.refresh, body),
  logout: (body: LogoutRequest) => post<void>(endpoints.platformAuth.logout, body),
  me: () => get<PlatformUserResponse>(endpoints.platformAuth.me, "platform"),
  updateProfile: (body: UpdateProfileRequest) =>
    patch<PlatformUserResponse>(endpoints.platformAuth.me, body, "platform"),
  /** Two-step sign-in on or off, confirmed by the current password. */
  setTwoFactor: (body: PlatformTwoFactorRequest) =>
    put<PlatformUserResponse>(endpoints.platformAuth.twoFactor, body, "platform"),
  changePassword: (body: ChangePasswordRequest) =>
    post<void>(endpoints.platformAuth.changePassword, body, "platform"),
};
