/**
 * Request payload types, taken from the generated backend schemas
 * (`@/types/schema`). Optional fields are omitted from the
 * JSON body (JSON.stringify drops undefined) so the backend treats them as
 * "unchanged", which is the PATCH semantics every partial update relies on.
 */

import type { Schemas } from "@/types/schema";

// ---------------------------------------------------------------------------
// Platform auth
// ---------------------------------------------------------------------------

export type RegisterRequest = Schemas["RegisterRequest"];

/** A new platform; the signed-in account becomes its first super user. */
export type CreatePlatformRequest = Schemas["CreatePlatformRequest"];

export type LoginRequest = Schemas["LoginRequest"];

export type RefreshTokenRequest = Schemas["RefreshTokenRequest"];

export type LogoutRequest = Schemas["LogoutRequest"];

export type ChangePasswordRequest = Schemas["ChangePasswordRequest"];
export type EmailVerificationCodeRequest = Schemas["EmailVerificationCodeRequest"];
export type EmailVerificationResendRequest = Schemas["EmailVerificationResendRequest"];
export type PlatformPasswordResetRequest = Schemas["PlatformPasswordResetRequest"];
export type PlatformPasswordResetConfirmRequest = Schemas["PlatformPasswordResetConfirmRequest"];

/** Re-authentication for self-service account deletion: supply either the
 * password or a code sent to one of the user's own addresses. */
export type DeleteOwnAccountRequest = Schemas["DeleteOwnAccountRequest"];

export interface OrgUserListParams {
  /** all | active | deactivated | deleted */
  status?: "all" | "active" | "deactivated" | "deleted";
  search?: string;
  /** Page index, from 0. */
  page?: number;
  size?: number;
}

export type UpdateProfileRequest = Schemas["UpdateProfileRequest"];
export type PlatformTwoFactorRequest = Schemas["PlatformTwoFactorRequest"];
export type AuthenticatorSignInRequest = Schemas["AuthenticatorSignInRequest"];
export type AuthenticatorCodeRequest = Schemas["AuthenticatorCodeRequest"];
export type CurrentPasswordRequest = Schemas["CurrentPasswordRequest"];
export type OrgTwoFactorRequest = Schemas["OrgTwoFactorRequest"];
export type OrgSignInCodeRequest = Schemas["OrgSignInCodeRequest"];
export type OrgIdentifyRequest = Schemas["OrgIdentifyRequest"];

// ---------------------------------------------------------------------------
// Platform & users
// ---------------------------------------------------------------------------

export type InviteMemberRequest = Schemas["InviteMemberRequest"];

export type UpdateMemberRoleRequest = Schemas["UpdateMemberRoleRequest"];

/** An invitation link's secret token, sent in the body (never in a URL). */
export type InvitationTokenRequest = Schemas["InvitationTokenRequest"];

// ---------------------------------------------------------------------------
// Organisations
// ---------------------------------------------------------------------------

export type CreateOrganisationRequest = Schemas["CreateOrganisationRequest"];

export type UpdateOrganisationRequest = Schemas["UpdateOrganisationRequest"];

// ---------------------------------------------------------------------------
// Organisation auth
// ---------------------------------------------------------------------------

export type OrgIdentifierType = "USERNAME" | "EMAIL" | "PHONE";

export type OrgLoginRequest = Schemas["OrgLoginRequest"];

// ---------------------------------------------------------------------------
// Organisation users
// ---------------------------------------------------------------------------

export type CreateOrganisationUserRequest = Schemas["CreateOrganisationUserRequest"];

export type UpdateOrganisationUserRequest = Schemas["UpdateOrganisationUserRequest"];

/** Deliver a verification code or link to one of a user's own addresses. */
export type SendUserVerificationRequest = Schemas["SendUserVerificationRequest"];

/** Sends the user a reset so they choose their own password. */
export type SendPasswordResetRequest = Schemas["SendPasswordResetRequest"];

/** Manual override of an address's verified state; no proof of ownership. */
export type SetAddressVerifiedRequest = Schemas["SetAddressVerifiedRequest"];

export type AddUserEmailRequest = Schemas["AddUserEmailRequest"];

export type AddUserPhoneRequest = Schemas["AddUserPhoneRequest"];

// ---------------------------------------------------------------------------
// Organisation roles
// ---------------------------------------------------------------------------

export type CreateOrganisationRoleRequest = Schemas["CreateOrganisationRoleRequest"];

export type UpdateOrganisationRoleRequest = Schemas["UpdateOrganisationRoleRequest"];

// ---------------------------------------------------------------------------
// Organisation auth config & session settings
// ---------------------------------------------------------------------------

export type UpdateOrganisationAuthConfigRequest = Schemas["UpdateOrganisationAuthConfigRequest"];

export type UpdateOrganisationTemplatesRequest = Schemas["UpdateOrganisationTemplatesRequest"];

export type UpdateOrganisationSessionSettingsRequest = Schemas["UpdateOrganisationSessionSettingsRequest"];

// ---------------------------------------------------------------------------
// Organisation user fields
// ---------------------------------------------------------------------------

export type CreateOrganisationUserFieldRequest = Schemas["CreateOrganisationUserFieldRequest"];

export type UpdateOrganisationUserFieldRequest = Schemas["UpdateOrganisationUserFieldRequest"];

// ---------------------------------------------------------------------------
// Organisation clients
// ---------------------------------------------------------------------------

export type CreateOrganisationClientRequest = Schemas["CreateOrganisationClientRequest"];

export type UpdateOrganisationClientRequest = Schemas["UpdateOrganisationClientRequest"];

// ---------------------------------------------------------------------------
// Organisation client links
// ---------------------------------------------------------------------------

export type CreateOrganisationClientLinkRequest = Schemas["CreateOrganisationClientLinkRequest"];

export type UpdateOrganisationClientLinkRequest = Schemas["UpdateOrganisationClientLinkRequest"];
