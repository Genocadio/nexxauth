/**
 * Response types, taken from the generated backend schemas (`@/types/schema`). Only
 * shapes the spec cannot express are written here, each derived from a schema.
 */

import type { Schemas } from "@/types/schema";

/** A platform the account belongs to, with its role there. */
export type PlatformMembershipSummary = Schemas["PlatformMembershipSummary"];

export type PlatformResponse = Schemas["PlatformResponse"];

export type PlatformUserResponse = Schemas["PlatformUserResponse"];

/** A member of a platform; `id` is the member's account id. */
export type PlatformMemberResponse = Schemas["PlatformMemberResponse"];

/** An invitation as the platform's admins see it (never its token). */
export type PlatformInvitationResponse = Schemas["PlatformInvitationResponse"];

/** A sent (or re-sent) invitation with its link's secret token, shown only once. */
export type SentInvitationResponse = Schemas["SentInvitationResponse"];

/** What an open invitation link is for. */
export type InvitationPreviewResponse = Schemas["InvitationPreviewResponse"];

export type AuthResponse = Schemas["AuthResponse"];

/** A console sign-in or sign-up: a session, or an email code to enter first. */
export type PlatformSignInResponse = Schemas["PlatformSignInResponse"];

/** A sign-in waiting for the code emailed to the account. */
/** A sign-in waiting for a code from the account's authenticator app. */
export type AuthenticatorChallenge = Schemas["AuthenticatorChallenge"];
export type AuthenticatorSetupResponse = Schemas["AuthenticatorSetupResponse"];
export type RecoveryCodesResponse = Schemas["RecoveryCodesResponse"];
export type EmailVerificationPending = Schemas["EmailVerificationPending"];

/** Whether the sign-in pages offer email verification and password reset. */
export type PlatformAuthOptionsResponse = Schemas["PlatformAuthOptionsResponse"];

export type OrganisationResponse = Schemas["OrganisationResponse"];

/** Slug availability + suggestions for a name/candidate. */
export type SlugCandidate = Schemas["SlugCandidate"];

export type SlugSuggestionResponse = Schemas["SlugSuggestionResponse"];

export type OrganisationRoleResponse = Schemas["OrganisationRoleResponse"];

export type OrganisationUserEmailResponse = Schemas["OrganisationUserEmailResponse"];

export type OrganisationUserPhoneResponse = Schemas["OrganisationUserPhoneResponse"];

export type OrganisationUserResponse = Schemas["OrganisationUserResponse"];

/**
 * Org sign-in answers. The backend sends one record and leaves out null fields, so the
 * generated type has every field optional; these narrow it by `status`.
 */
type OrgAuthBody = Schemas["OrgAuthResponse"];

/** Signed in: a session for the organisation. */
export type OrgSessionResponse = OrgAuthBody &
  Required<Pick<OrgAuthBody, "accessToken" | "refreshToken" | "tokenType" | "expiresInSeconds" | "user" | "actions">> & {
    status: "AUTHENTICATED";
  };

/** Not signed in yet: a step (a code, an address to verify, …) is open, finished with `actionToken`. */
export type OrgActionRequiredResponse = OrgAuthBody &
  Required<Pick<OrgAuthBody, "actionToken" | "expiresInSeconds" | "actions">> & {
    status: "ACTION_REQUIRED";
  };

export type OrgAuthResponse = OrgSessionResponse | OrgActionRequiredResponse;

/** Something an organisation user should do, with how strongly and a sentence to show them. */
export type OrgAuthStep = Schemas["OrgAuthStep"];

/**
 * Acknowledgement that a verification value was sent. Carries no secret: the
 * code or link itself only ever reaches the user, through the notification
 * service. `accessToken` is the action token the *user's* app uses to complete
 * a password reset without re-sending their identifier.
 */
export type VerificationRequestResponse = Schemas["VerificationRequestResponse"];

export type OrganisationAuthConfigResponse = Schemas["OrganisationAuthConfigResponse"];

export type EmailTemplateConfig = Schemas["EmailTemplate"];

export type SmsTemplateConfig = Schemas["SmsTemplate"];

export type OrganisationNotificationTemplates = Schemas["OrganisationTemplatesResponse"];

export type OrganisationSessionSettingsResponse = Schemas["OrganisationSessionSettingsResponse"];

export type OrganisationUserFieldResponse = Schemas["OrganisationUserFieldResponse"];

export type OrganisationKeyResponse = Schemas["OrganisationKeyResponse"];

export type OrganisationClientLinkResponse = Schemas["OrganisationClientLinkResponse"];

export type OrganisationClientResponse = Schemas["OrganisationClientResponse"];

/** A client after the organisation's defaults are filled in; each TTL says where it comes from. */
export type EffectiveClientSettings = Schemas["EffectiveClientSettingsResponse"];

/** What a client type may do: its allowed and default services. */
export type ClientTypeInfo = Schemas["ClientTypeResponse"];

/** Full display name of a person. */
export function fullName(user: Pick<PlatformUserResponse | OrganisationUserResponse, "firstName" | "lastName">): string {
  return [user.firstName, user.lastName].filter(Boolean).join(" ");
}

// ---------------------------------------------------------------------------
// Logs
// ---------------------------------------------------------------------------

export type LogLevel = "INFO" | "WARN" | "ERROR";

export type LogCategory = "AUTH" | "USER_MANAGEMENT" | "ORG_MANAGEMENT" | "CONFIG" | "SECURITY" | "PAYMENTS";

/** The backend sends level and category as plain strings; these are the values it uses. */
export type LogEntryResponse = Omit<Schemas["LogEntryResponse"], "level" | "category"> & {
  level: LogLevel;
  category: LogCategory;
};

/** Where a page sits in a list: its index (from 0), size, and the list's totals. */
export type PageInfo = Schemas["PageInfo"];

/** One page of a list that grows with use (users, sessions, payments, logs, …). */
export interface PageResponse<T> {
  content: T[];
  page: PageInfo;
}

export type LogPage = PageResponse<LogEntryResponse>;

/** Counts over the sessions a filtered list would show, across every page. */
export type OrganisationSessionSummaryResponse = Schemas["OrganisationSessionSummaryResponse"];

/** An organisation's accounts, counted by the server across the whole organisation. */
export type OrganisationUserSummaryResponse = Schemas["OrganisationUserSummaryResponse"];

// ---------------------------------------------------------------------------
// Sessions
// ---------------------------------------------------------------------------

export type OrganisationSessionResponse = Schemas["OrganisationSessionResponse"];

export type SessionTimelineEvent = Schemas["SessionTimelineEvent"];
