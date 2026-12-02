/**
 * Request payload types — mirrors of the backend request DTO records under
 * com.nexxserve.nexxauth.dto.request. Optional fields are omitted from the
 * JSON body (JSON.stringify drops undefined) so the backend treats them as
 * "unchanged", which is the PATCH semantics every partial update relies on.
 */

import type {
  AuthType,
  ClientType,
  Permission,
  Role,
  UserFieldType,
  UserLoginMethod,
  VerificationChannel,
  VerificationDelivery,
} from "@/types/enums";

// ---------------------------------------------------------------------------
// Platform auth
// ---------------------------------------------------------------------------

export interface RegisterRequest {
  firstName: string;
  lastName: string;
  email: string;
  password: string;
  phone?: string;
  platformName: string;
  /** Derived from the platform name when omitted; immutable afterwards. */
  platformSlug?: string;
}

export interface LoginRequest {
  email: string;
  password: string;
}

export interface RefreshTokenRequest {
  refreshToken: string;
}

export interface LogoutRequest {
  refreshToken: string;
}

export interface ChangePasswordRequest {
  currentPassword: string;
  newPassword: string;
}

/** Re-authentication for self-service account deletion: supply either the
 * password or a code sent to one of the user's own addresses. */
export interface DeleteOwnAccountRequest {
  password?: string;
  verificationCode?: string;
  channel?: VerificationChannel;
}

export interface OrgUserListParams {
  /** all | active | deactivated | deleted */
  status?: "all" | "active" | "deactivated" | "deleted";
  search?: string;
}

export interface UpdateProfileRequest {
  firstName?: string;
  lastName?: string;
  phone?: string;
}

// ---------------------------------------------------------------------------
// Platform & users
// ---------------------------------------------------------------------------

export interface AddPlatformUserRequest {
  firstName: string;
  lastName: string;
  email: string;
  password: string;
  phone?: string;
  role?: Role;
}

export interface UpdateUserRequest {
  firstName?: string;
  lastName?: string;
  phone?: string;
  role?: Role;
  enabled?: boolean;
}

// ---------------------------------------------------------------------------
// Organisations
// ---------------------------------------------------------------------------

export interface CreateOrganisationRequest {
  name: string;
  slug?: string;
  description?: string;
}

export interface UpdateOrganisationRequest {
  name?: string;
  slug?: string;
  description?: string;
  /** Legacy switch: true = email required + login identifier, username not. */
  useEmailAsUsername?: boolean;
  emailRequired?: boolean;
  usernameRequired?: boolean;
  phoneRequired?: boolean;
  emailCanLogin?: boolean;
  usernameCanLogin?: boolean;
  phoneCanLogin?: boolean;
  /** Onboarding wizard progress: 1..7 = step, 8 = complete. */
  onboardingStep?: number;
}

// ---------------------------------------------------------------------------
// Organisation auth
// ---------------------------------------------------------------------------

export interface OrgRegisterRequest {
  username?: string;
  email?: string;
  phone?: string;
  password?: string;
  firstName: string;
  /** Optional; omit or pass "" for users without a last name. */
  lastName?: string;
  metadata?: Record<string, string>;
}

export type OrgIdentifierType = "USERNAME" | "EMAIL" | "PHONE";

export interface OrgLoginRequest {
  /** Email, phone, or username. Can be omitted if using an action token in the Authorization header. */
  identifier?: string;
  /** What kind of identifier is being sent (EMAIL, PHONE, USERNAME); required for PASSWORD and PASSWORDLESS modes. */
  identifierType?: OrgIdentifierType;
  /** Authentication mode: PASSWORD, PASSWORDLESS, OTP, or VERIFY. */
  mode?: AuthType;
  /** Legacy auth method alias; defaults to PASSWORD. */
  authType?: AuthType;
  /** Required when mode/authType is PASSWORD. */
  password?: string;
  /** Verification code for VERIFY or OTP / PASSWORDLESS login. */
  verificationCode?: string;
  /** Legacy alias for verificationCode. */
  otpCode?: string;
  /** Organisation ID — used by the portal flow when no X-Client-Id header is present. */
  organisationId?: number;
}

// ---------------------------------------------------------------------------
// Organisation users
// ---------------------------------------------------------------------------

export interface CreateOrganisationUserRequest {
  firstName: string;
  /** Optional; omit or pass "" for users without a last name. */
  lastName?: string;
  username?: string;
  email?: string;
  phone?: string;
  roleIds?: number[];
  /** Omit to create the user without auth (cannot log in until set). */
  password?: string;
  /** Forces the user to change this password at their next sign-in. */
  temporaryPassword?: boolean;
  /** Which credential the user may sign in with. Omitted without a password
   * leaves the user a placeholder with no usable credential. */
  loginMethod?: UserLoginMethod;
  metadata?: Record<string, string>;
}

export interface UpdateOrganisationUserRequest {
  firstName?: string;
  lastName?: string;
  /** Pass "" to clear; omitted to keep. */
  username?: string;
  /** Pass "" to clear; omitted to keep. */
  email?: string;
  /** Pass "" to clear; omitted to keep. */
  phone?: string;
  enabled?: boolean;
  /** Replaces the whole role set; [] clears all roles. */
  roleIds?: number[];
  /** Resets the password. */
  password?: string;
  /** Force a change of the password just set, at the user's next sign-in. */
  temporaryPassword?: boolean;
  /** Which credential the user may sign in with. Omitted keeps the current
   * method; set with an empty password to move a user to one-time codes
   * instead of locking them out. */
  loginMethod?: UserLoginMethod;
  /** Challenge for the email to be proven at the user's next password login. */
  requireEmailVerificationAtNextLogin?: boolean;
  /** Challenge for the phone to be proven at the user's next password login. */
  requirePhoneVerificationAtNextLogin?: boolean;
  metadata?: Record<string, string>;
}

/** Deliver a verification code or link to one of a user's own addresses. */
export interface SendUserVerificationRequest {
  channel: VerificationChannel;
  /** Required for EMAIL, ignored otherwise. */
  emailId?: number;
  /** Required for SMS, ignored otherwise. */
  phoneId?: number;
  delivery?: VerificationDelivery;
}

/** Sends the user a reset so they choose their own password. */
export interface SendPasswordResetRequest {
  emailId?: number;
  phoneId?: number;
  delivery?: VerificationDelivery;
}

/** Manual override of an address's verified state; no proof of ownership. */
export interface SetAddressVerifiedRequest {
  verified: boolean;
}

export interface AddUserEmailRequest {
  email: string;
  /** Make this the primary address; defaults to false server-side. */
  isPrimary?: boolean;
}

export interface AddUserPhoneRequest {
  phone: string;
  isPrimary?: boolean;
}

// ---------------------------------------------------------------------------
// Organisation roles
// ---------------------------------------------------------------------------

export interface CreateOrganisationRoleRequest {
  name: string;
  permissions?: Permission[];
  /** When true, new users of the org inherit this role automatically on register. */
  isDefault?: boolean;
}

export interface UpdateOrganisationRoleRequest {
  name?: string;
  permissions?: Permission[];
  /** Toggles automatic inheritance of this role by new users. */
  isDefault?: boolean;
}

// ---------------------------------------------------------------------------
// Organisation auth config & session settings
// ---------------------------------------------------------------------------

export interface UpdateOrganisationAuthConfigRequest {
  authType?: AuthType;
  /** When false, password authentication is disabled for the org. */
  passwordEnabled?: boolean;
  passwordMinLength?: number;
  passwordMaxLength?: number;
  passwordExpirationDays?: number;
  passwordHistoryCount?: number;
  emailVerificationEnabled?: boolean;
  phoneVerificationEnabled?: boolean;
  passwordResetEnabled?: boolean;
  otpLoginEnabled?: boolean;
  twoFactorEnabled?: boolean;
  verificationMode?: "OTP" | "LINK";
  requireEmailVerificationOnRegister?: boolean;
  requirePhoneVerificationOnRegister?: boolean;
  enforceEmailVerificationForExistingUsers?: boolean;
  enforcePhoneVerificationForExistingUsers?: boolean;
}

export interface UpdateOrganisationTemplatesRequest {
  emailSubject?: string;
  emailBody?: string;
  emailHtml?: string;
  smsBody?: string;
}

export interface UpdateOrganisationSessionSettingsRequest {
  accessTokenTtlSeconds?: number;
  refreshTokenTtlSeconds?: number;
  maxSessionsPerUser?: number;
}

// ---------------------------------------------------------------------------
// Organisation user fields
// ---------------------------------------------------------------------------

export interface CreateOrganisationUserFieldRequest {
  key: string;
  fieldType: UserFieldType;
  loginEnabled?: boolean;
  /** When true, every user must have a value for this field. */
  required?: boolean;
}

export interface UpdateOrganisationUserFieldRequest {
  fieldType?: UserFieldType;
  loginEnabled?: boolean;
  required?: boolean;
}

// ---------------------------------------------------------------------------
// Organisation clients
// ---------------------------------------------------------------------------

export interface CreateOrganisationClientRequest {
  name: string;
  type: ClientType;
  requireAuthentication?: boolean;
  enabled?: boolean;
  settings?: Record<string, string>;
  accessTokenTtlSeconds?: number | null;
  refreshTokenTtlSeconds?: number | null;
  maxSessionsPerUser?: number | null;
  allowRegister?: boolean;
  allowLogin?: boolean;
  allowedRoles?: string[] | null;
  roleRestrictionMode?: "NONE" | "ALLOWLIST" | "BLOCKLIST" | null;
}

export interface UpdateOrganisationClientRequest {
  name?: string;
  requireAuthentication?: boolean;
  enabled?: boolean;
  settings?: Record<string, string>;
  /** Pass a positive value to set, or -1 to clear back to org default. */
  accessTokenTtlSeconds?: number | null;
  refreshTokenTtlSeconds?: number | null;
  maxSessionsPerUser?: number | null;
  allowRegister?: boolean;
  allowLogin?: boolean;
  allowedRoles?: string[] | null;
  roleRestrictionMode?: "NONE" | "ALLOWLIST" | "BLOCKLIST" | null;
}

// ---------------------------------------------------------------------------
// Organisation client links
// ---------------------------------------------------------------------------

export interface CreateOrganisationClientLinkRequest {
  origin: string;
  allowCors?: boolean;
  limitSource?: boolean;
}

export interface UpdateOrganisationClientLinkRequest {
  origin?: string;
  allowCors?: boolean;
  limitSource?: boolean;
}
