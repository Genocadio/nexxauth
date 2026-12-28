import { z } from "zod";
import { PLATFORM_PASSWORD, SLUG_PATTERN } from "@/lib/constants";
import type { ClientService, ClientType, UserFieldType } from "@/types/enums";

/**
 * Shared zod schemas. The rules mirror the backend's bean validation so the
 * UI gives the same answers the API would (names, lengths, slug patterns,
 * TTL bounds, cross-field rules).
 */

const slugMessage = "Lowercase letters, digits and single hyphens";

/** Optional slug field: empty string is accepted and treated as "absent". */
const optionalSlug = z.union([z.string().trim().regex(SLUG_PATTERN, slugMessage).max(100), z.literal("")]);

const optionalEmail = z.union([z.email("Enter a valid email").max(255), z.literal("")]);
const optionalLongText = z.union([z.string().trim().max(1000, "At most 1000 characters"), z.literal("")]);
const optionalPhone = z.union([z.string().trim().max(30, "At most 30 characters"), z.literal("")]);

const requiredName = (max: number, label = "This field") =>
  z.string().trim().min(1, `${label} is required`).max(max, `At most ${max} characters`);

/** Optional name field: empty string is accepted and treated as "absent". */
const optionalName = (max: number) =>
  z.union([z.string().trim().max(max, `At most ${max} characters`), z.literal("")]);

// ---------------------------------------------------------------------------
// Platform auth
// ---------------------------------------------------------------------------

export const loginSchema = z.object({
  email: z.email("Enter a valid email"),
  password: z.string().min(1, "Password is required"),
});

/** The system owner's first password, chosen through the one-time setup link. */
export const systemSetupSchema = z
  .object({
    password: z.string().min(12, "Use at least 12 characters").max(72, "Use at most 72 characters"),
    confirm: z.string(),
  })
  .refine((v) => v.password === v.confirm, { message: "The passwords do not match", path: ["confirm"] });

export const registerSchema = z.object({
  firstName: requiredName(100, "First name"),
  lastName: requiredName(100, "Last name"),
  email: z.email("Enter a valid email"),
  password: z
    .string()
    .min(PLATFORM_PASSWORD.min, `At least ${PLATFORM_PASSWORD.min} characters`)
    .max(PLATFORM_PASSWORD.max, `At most ${PLATFORM_PASSWORD.max} characters`),
  phone: optionalPhone,
});

/** A 6-digit code emailed to a console account. */
const emailCode = z.string().trim().regex(/^\d{6}$/, "Enter the 6-digit code");

export const emailCodeSchema = z.object({ code: emailCode });

export const passwordResetRequestSchema = z.object({ email: z.email("Enter a valid email") });

export const passwordResetConfirmSchema = z
  .object({
    code: emailCode,
    newPassword: z
      .string()
      .min(PLATFORM_PASSWORD.min, `At least ${PLATFORM_PASSWORD.min} characters`)
      .max(PLATFORM_PASSWORD.max, `At most ${PLATFORM_PASSWORD.max} characters`),
    confirm: z.string(),
  })
  .refine((v) => v.newPassword === v.confirm, { message: "The passwords do not match", path: ["confirm"] });

export const createPlatformSchema = z.object({
  name: requiredName(120, "Platform name"),
  slug: optionalSlug,
});

export const changePasswordSchema = z.object({
  currentPassword: z.string().min(1, "Current password is required"),
  newPassword: z
    .string()
    .min(PLATFORM_PASSWORD.min, `At least ${PLATFORM_PASSWORD.min} characters`)
    .max(PLATFORM_PASSWORD.max, `At most ${PLATFORM_PASSWORD.max} characters`),
});

export const updateProfileSchema = z.object({
  firstName: requiredName(100, "First name"),
  lastName: requiredName(100, "Last name"),
  phone: optionalPhone,
});

// ---------------------------------------------------------------------------
// Platform members
// ---------------------------------------------------------------------------

export const inviteMemberSchema = z.object({
  email: z.email("Enter a valid email").max(255, "At most 255 characters"),
  role: z.enum(["SUPER_USER", "READ_ONLY"]),
});

// ---------------------------------------------------------------------------
// Organisations
// ---------------------------------------------------------------------------

export const createOrganisationSchema = z.object({
  name: requiredName(200, "Organisation name"),
  slug: optionalSlug,
  description: optionalLongText,
});

export const updateOrganisationSchema = z.object({
  name: z.union([z.string().trim().min(1).max(200), z.literal("")]),
  description: optionalLongText,
  useEmailAsUsername: z.boolean().optional(),
  emailRequired: z.boolean().optional(),
  usernameRequired: z.boolean().optional(),
  phoneRequired: z.boolean().optional(),
  emailCanLogin: z.boolean().optional(),
  usernameCanLogin: z.boolean().optional(),
  phoneCanLogin: z.boolean().optional(),
  onboardingStep: z.number().int().min(1).max(8).optional(),
});

/** How a payment flagged for review was settled, e.g. "Refunded via MoMo ref 1234". */
export const paymentReviewSchema = z.object({
  note: z.string().trim().min(1, "Say how it was settled").max(200, "At most 200 characters"),
});

/** The organisation's webhook receiver: an https URL, or empty to clear it. */
export const webhookReceiverSchema = z.object({
  webhookUrl: z.union([
    z.literal(""),
    z.url({ protocol: /^https$/, message: "Enter an https:// URL" }).max(500, "At most 500 characters"),
  ]),
});

// ---------------------------------------------------------------------------
// Organisation auth (org user portal)
// ---------------------------------------------------------------------------

export const orgLoginSchema = z.object({
  identifier: z.string().trim().min(1, "Identifier is required").max(255),
  password: z.string().min(1, "Password is required"),
});

// ---------------------------------------------------------------------------
// Organisation users
// ---------------------------------------------------------------------------

/**
 * Form shape shared by the create/edit org user dialog. `enabled` is only
 * submitted when editing; the dialog branches at submit time.
 */
export const orgUserFormSchema = z.object({
  firstName: requiredName(100, "First name"),
  lastName: optionalName(100),
  username: z.union([z.string().trim().max(100), z.literal("")]),
  email: optionalEmail,
  phone: z.union([z.string().trim().max(30, "At most 30 characters"), z.literal("")]),
  enabled: z.boolean(),
  roleIds: z.array(z.number().int()),
  password: z.union([z.string().max(72, "At most 72 characters"), z.literal("")]),
});

// ---------------------------------------------------------------------------
// Organisation user settings (per-tab forms in the Settings dialog)
// ---------------------------------------------------------------------------

/** Adding a second email address to a user. */
export const addUserEmailSchema = z.object({ email: z.email("Enter a valid email").max(255) });

/** Adding a phone number to a user. */
export const addUserPhoneSchema = z.object({
  phone: z.string().trim().min(1, "Phone is required").max(30, "At most 30 characters"),
});

/** Profile tab: names, username and the org's own user-field values. */
export const orgUserProfileSchema = z.object({
  firstName: requiredName(100, "First name"),
  lastName: optionalName(100),
  username: z.union([z.string().trim().max(100), z.literal("")]),
});

/** Security tab: setting a password directly. */
export const orgUserPasswordSchema = z.object({
  password: z.string().min(1, "Enter a password").max(72, "At most 72 characters"),
});

// ---------------------------------------------------------------------------
// Organisation roles
// ---------------------------------------------------------------------------

const permissionEnum = z.enum([
  "ORGANISATION_USER_READ",
  "ORGANISATION_USER_CREATE",
  "ORGANISATION_USER_UPDATE",
  "ORGANISATION_USER_DELETE",
  "ORGANISATION_USER_FIELD_READ",
  "ORGANISATION_USER_FIELD_CREATE",
  "ORGANISATION_USER_FIELD_UPDATE",
  "ORGANISATION_USER_FIELD_DELETE",
]);

export const roleSchema = z.object({
  name: requiredName(100, "Role name"),
  permissions: z.array(permissionEnum),
  isDefault: z.boolean(),
});

// ---------------------------------------------------------------------------
// Org auth config & session settings
// ---------------------------------------------------------------------------

export const authConfigSchema = z
  .object({
    authType: z.enum(["PASSWORD", "OTP", "PASSWORDLESS", "VERIFY"]),
    passwordEnabled: z.boolean(),
    passwordMinLength: z.number().int().min(1).max(72),
    passwordMaxLength: z.number().int().min(1).max(72),
    passwordExpirationDays: z.number().int().min(0).max(3650),
    passwordHistoryCount: z.number().int().min(0).max(50),
    emailVerificationEnabled: z.boolean().optional(),
    phoneVerificationEnabled: z.boolean().optional(),
    passwordResetEnabled: z.boolean().optional(),
    otpLoginEnabled: z.boolean().optional(),
    twoFactorEnabled: z.boolean().optional(),
    verificationMode: z.enum(["OTP", "LINK"]).optional(),
    requireEmailVerificationOnRegister: z.boolean().optional(),
    requirePhoneVerificationOnRegister: z.boolean().optional(),
    enforceEmailVerificationForExistingUsers: z.boolean().optional(),
    enforcePhoneVerificationForExistingUsers: z.boolean().optional(),
    verificationGraceDays: z.number().int().min(0).max(90).optional(),
  })
  .refine((v) => v.passwordMinLength <= v.passwordMaxLength, {
    message: "Minimum length cannot exceed maximum length",
    path: ["passwordMinLength"],
  });

export const sessionSettingsSchema = z
  .object({
    accessTokenTtlSeconds: z.number().int().min(60).max(86400),
    refreshTokenTtlSeconds: z.number().int().min(300).max(31536000),
    maxSessionsPerUser: z.number().int().min(1).max(100),
  })
  .refine((v) => v.refreshTokenTtlSeconds > v.accessTokenTtlSeconds, {
    message: "Refresh token lifetime must outlive the access token",
    path: ["refreshTokenTtlSeconds"],
  });

// ---------------------------------------------------------------------------
// Organisation user fields
// ---------------------------------------------------------------------------

export const userFieldSchema = z.object({
  key: z
    .string()
    .trim()
    .regex(SLUG_PATTERN, slugMessage)
    .max(100, "At most 100 characters"),
  fieldType: z.enum(["STRING", "NUMBER", "BOOLEAN", "DATE", "EMAIL", "LINK"] as const satisfies readonly UserFieldType[]),
  loginEnabled: z.boolean().optional(),
  required: z.boolean().optional(),
});

// ---------------------------------------------------------------------------
// Organisation clients
// ---------------------------------------------------------------------------

/**
 * Form shape shared by the create/edit client dialog.
 */
export const orgClientFormSchema = z.object({
  name: requiredName(100, "Name"),
  type: z.enum(["WEB", "ANDROID", "IOS", "SERVER"] as const satisfies readonly ClientType[]),
  requireAuthentication: z.boolean(),
  enabled: z.boolean(),
  /** Only SERVER clients may hold services; the dialog keeps this empty for the others. */
  services: z.array(z.enum(["USERS", "PAYMENTS", "NOTIFICATIONS", "WEBHOOKS"] as const satisfies readonly ClientService[])),
});

