import type { Schemas } from "@/types/schema";

/**
 * Enums mirroring the backend entities. Each enum ships with display metadata
 * (label / description / badge tone) so the UI renders them consistently and
 * never repeats the mapping.
 */

export type Role = Schemas["PlatformMemberResponse"]["role"];

/** Lifecycle of a platform invitation; only PENDING ones can be answered. */
export type InvitationStatus = Schemas["PlatformInvitationResponse"]["status"];

/** Which slug space a slug-suggestion lookup targets. */
export type SlugType = Schemas["SlugSuggestionResponse"]["type"];

export const ROLE_META: Record<Role, { label: string; description: string }> = {
  SUPER_USER: { label: "Super user", description: "Full management rights within the platform" },
  READ_ONLY: { label: "Read only", description: "Can authenticate and read platform data only" },
};

export type AuthType = Schemas["OrganisationAuthConfigResponse"]["authType"];

/**
 * How one organisation user signs in, chosen per user by an administrator.
 * Distinct from {@link AuthType}: that is the organisation-wide method, this is
 * the account's own. PASSWORD and OTP are the opt-in restrictions, so
 * PASSWORD_OR_OTP is the default and keeps an existing account working.
 */
export type UserLoginMethod = Schemas["OrganisationUserResponse"]["loginMethod"];

export const USER_LOGIN_METHOD_META: Record<UserLoginMethod, { label: string; description: string }> = {
  PASSWORD: { label: "Password", description: "Sign in with a password only — a one-time code is refused" },
  OTP: { label: "One-time code", description: "Sign in with a one-time code only — the password is not accepted" },
  PASSWORD_OR_OTP: { label: "Password or one-time code", description: "Accept either credential" },
};

export type UserFieldType = Schemas["OrganisationUserFieldResponse"]["fieldType"];

/** Where a verification value is sent: the address kind it maps to. */
export type VerificationChannel = Schemas["VerificationRequestResponse"]["channel"];

/** How a verification value is delivered: a typed code, or a link to open. */
export type VerificationDelivery = Schemas["VerificationRequestResponse"]["delivery"];

export const USER_FIELD_TYPE_META: Record<UserFieldType, { label: string; description: string }> = {
  STRING: { label: "Text", description: "Trimmed text (case-insensitive matching)" },
  NUMBER: { label: "Number", description: "Canonical decimal value (1.50 == 1.5)" },
  BOOLEAN: { label: "Boolean", description: "true / false" },
  DATE: { label: "Date", description: "ISO date (yyyy-MM-dd)" },
  EMAIL: { label: "Email", description: "Normalized email address" },
  LINK: { label: "Link", description: "http(s) URL" },
};

export type Permission = Schemas["OrganisationRoleResponse"]["permissions"][number];

export const ALL_PERMISSIONS: Permission[] = [
  "ORGANISATION_USER_READ",
  "ORGANISATION_USER_CREATE",
  "ORGANISATION_USER_UPDATE",
  "ORGANISATION_USER_DELETE",
  "ORGANISATION_USER_FIELD_READ",
  "ORGANISATION_USER_FIELD_CREATE",
  "ORGANISATION_USER_FIELD_UPDATE",
  "ORGANISATION_USER_FIELD_DELETE",
];

export const PERMISSION_META: Record<Permission, { label: string; description: string }> = {
  ORGANISATION_USER_READ: { label: "Read users", description: "View the organisation user directory" },
  ORGANISATION_USER_CREATE: { label: "Create users", description: "Add users to the organisation" },
  ORGANISATION_USER_UPDATE: { label: "Update users", description: "Edit users, roles and passwords" },
  ORGANISATION_USER_DELETE: { label: "Delete users", description: "Remove users from the organisation" },
  ORGANISATION_USER_FIELD_READ: { label: "Read user fields", description: "View organisation-defined user fields" },
  ORGANISATION_USER_FIELD_CREATE: { label: "Create user fields", description: "Define new user fields" },
  ORGANISATION_USER_FIELD_UPDATE: { label: "Update user fields", description: "Edit user field configuration" },
  ORGANISATION_USER_FIELD_DELETE: { label: "Delete user fields", description: "Remove user fields" },
};

/** Badge tones used by shared components, matching shadcn variants. */
export type BadgeTone = "default" | "secondary" | "success" | "destructive" | "warning" | "outline";

export const ROLE_TONE: Record<Role, BadgeTone> = { SUPER_USER: "warning", READ_ONLY: "secondary" };
export const USER_FIELD_TYPE_TONE: Record<UserFieldType, BadgeTone> = {
  STRING: "secondary",
  NUMBER: "default",
  BOOLEAN: "warning",
  DATE: "outline",
  EMAIL: "success",
  LINK: "default",
};

// ---------------------------------------------------------------------------
// Organisation clients
// ---------------------------------------------------------------------------

export type ClientType = Schemas["OrganisationClientResponse"]["type"];

/** How the backend treats `requireAuthentication` for each client type. */
export type ClientAuthMode = "none" | "auth" | "optional";

export const CLIENT_TYPE_META: Record<ClientType, { label: string; description: string }> = {
  WEB: { label: "Web", description: "Browser app — signs users in, never authenticated itself" },
  ANDROID: { label: "Android", description: "Android app — can require a static token" },
  IOS: { label: "iOS", description: "iOS app — can require a static token" },
  SERVER: { label: "Server", description: "Backend service — always authenticated with a static token" },
};

/** Whether the type forces auth off / on, or lets the owner choose. */
export const CLIENT_TYPE_AUTH_MODE: Record<ClientType, ClientAuthMode> = {
  WEB: "none",
  ANDROID: "optional",
  IOS: "optional",
  SERVER: "auth",
};

/** An organisation API a SERVER client may call with its own token. */
export type ClientService = Schemas["OrganisationClientResponse"]["services"][number];

export const CLIENT_SERVICE_META: Record<ClientService, { label: string; description: string }> = {
  USERS: { label: "Users", description: "List, create, update and delete the organisation's users" },
  PAYMENTS: { label: "Payments", description: "Create payments and read them — moves money, so off by default" },
  NOTIFICATIONS: { label: "Notifications", description: "Read the delivery records of codes and links sent" },
  WEBHOOKS: { label: "Webhooks", description: "Read webhook deliveries, send them again, send test events" },
};

export const CLIENT_TYPE_TONE: Record<ClientType, BadgeTone> = {
  WEB: "secondary",
  ANDROID: "default",
  IOS: "default",
  SERVER: "warning",
};
