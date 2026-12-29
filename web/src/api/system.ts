import type { Schemas } from "@/types/schema";
import { notifyApiName, type NotifyChannel } from "@/lib/notify-channels";

export type SystemOverview = Schemas["SystemOverviewResponse"];
export type SystemPlatform = Schemas["SystemPlatformSummary"];
export type SystemPlatformDetail = Schemas["SystemPlatformDetail"];
export type PlatformServices = Schemas["PlatformServicesResponse"];
export type PlatformServiceName = "NEXXNOTIFY" | "NEXXPAY";

/** A NexxNotify provider account, as NexxNotify returns it (secrets masked). */
export type NotifyProfile = {
  id: string;
  scope: "global" | "tenant";
  tenant_id?: string | null;
  channel: "email" | "sms" | "whatsapp" | "push";
  provider: string;
  name: string;
  config: Record<string, string>;
  enabled: boolean;
  is_default: boolean;
};
/** NexxNotify's answer to a test send; detail is the provider's own error, secrets masked. */
export type NotifyTestResult = { status: string; provider?: string; error?: string; detail?: string };
export type NotifyProviderCatalog = { id: string; name: string; channels: string[]; fields: string[] };
export type NotifyConfigSnapshot = {
  /** enabled is the effective state (switched on and a provider can send it); has_provider: a stored profile or NexxNotify's environment can send it. Absent from older NexxNotify builds. */
  channels: { channel: string; enabled: boolean; has_provider?: boolean }[];
  profiles: NotifyProfile[];
  provider_catalog: NotifyProviderCatalog[];
};

export type SystemNexxpayConfig = Schemas["SystemNexxpayResponse"];
export type SystemPaymentMethod = Schemas["SystemPaymentMethodResponse"];
export type PaymentKeysTest = Schemas["PaymentKeysTestResponse"];
type PaymentMethodName = SystemPaymentMethod["method"];
export type PlatformPaymentRate = Schemas["PlatformPaymentRateResponse"];
export type SystemPayment = Schemas["SystemPaymentResponse"];
export type SystemPaymentPage = Schemas["PageResponseSystemPaymentResponse"];
export type SystemPaymentSummary = Schemas["SystemPaymentSummaryResponse"];
export type SystemPaymentTotals = Schemas["SystemPaymentTotals"];
export type SystemPaymentEvent = Schemas["PaymentEventResponse"];
export type PaymentGroupBy = "DAY" | "MONTH" | "PLATFORM" | "ORGANISATION" | "METHOD" | "PROVIDER" | "SINK";
/** The filters of the owner's payment list and summary; empty values do not filter. */
export type SystemPaymentFilter = {
  platform?: string;
  organisationId?: number;
  method?: PaymentMethodName;
  provider?: string;
  status?: SystemPayment["status"];
  sink?: SystemPayment["sink"];
  sandbox?: boolean;
  needsReview?: boolean;
  from?: string;
  to?: string;
  zone?: string;
};

function query(filter: SystemPaymentFilter, extra: Record<string, string | number>): string {
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries({ ...filter, ...extra })) {
    if (value !== undefined && value !== "") params.set(key, String(value));
  }
  return params.toString();
}

/** Raised for any refused owner API call; 401 means the session is over (the console frame then returns to sign-in). */
export class SystemApiError extends Error {
  constructor(message: string, readonly status: number) {
    super(message);
  }
}

/**
 * The system owner API, through the console's own /system/api routes: the
 * session token stays in an httpOnly cookie and never reaches this code.
 */
async function call<T>(method: string, path: string, body?: unknown): Promise<T> {
  const res = await fetch(`/system/api${path}`, {
    method,
    headers: body === undefined ? undefined : { "Content-Type": "application/json" },
    body: body === undefined ? undefined : JSON.stringify(body),
    credentials: "same-origin",
  });
  const text = await res.text();
  const data: unknown = text ? JSON.parse(text) : undefined;
  if (!res.ok) {
    const message = (data as { message?: string; error?: string } | undefined);
    throw new SystemApiError(message?.message ?? message?.error ?? `Request failed (${res.status})`, res.status);
  }
  return data as T;
}

export const systemApi = {
  signIn: (email: string, password: string) => call<{ email: string }>("POST", "/sign-in", { email, password }),
  setUp: (token: string, password: string) => call<{ email: string }>("POST", "/setup", { token, password }),
  signOut: () => call<void>("POST", "/sign-out"),
  me: () => call<{ email: string }>("GET", "/me"),

  overview: () => call<SystemOverview>("GET", "/overview"),
  platforms: () => call<SystemPlatform[]>("GET", "/platforms"),
  platform: (slug: string) => call<SystemPlatformDetail>("GET", `/platforms/${encodeURIComponent(slug)}`),
  setService: (slug: string, service: PlatformServiceName, enabled: boolean) =>
    call<PlatformServices>("PUT", `/platforms/${encodeURIComponent(slug)}/services/${service}`, { enabled }),
  setChannelAccess: (slug: string, channel: NotifyChannel, allowed: boolean) =>
    call<PlatformServices>("PUT", `/platforms/${encodeURIComponent(slug)}/notify-channels/${channel}`, { allowed }),
  setSuperUserTwoStep: (slug: string, required: boolean) =>
    call<SystemPlatformDetail>("PUT", `/platforms/${encodeURIComponent(slug)}/super-user-two-step`, { enabled: required }),
  setMemberEnabled: (slug: string, userId: number, enabled: boolean) =>
    call<void>("PUT", `/platforms/${encodeURIComponent(slug)}/members/${userId}`, { enabled }),
  setClientEnabled: (slug: string, orgId: number, clientId: number, enabled: boolean) =>
    call<void>("PUT", `/platforms/${encodeURIComponent(slug)}/orgs/${orgId}/clients/${clientId}`, { enabled }),
  rotateKey: (slug: string, orgId: number) =>
    call<void>("POST", `/platforms/${encodeURIComponent(slug)}/orgs/${orgId}/rotate-key`),

  nexxpayConfig: () => call<SystemNexxpayConfig>("GET", "/services/nexxpay/config"),
  setPaymentMethodOffered: (method: PaymentMethodName, enabled: boolean) =>
    call<SystemPaymentMethod>("PUT", `/services/nexxpay/methods/${method}`, { enabled }),
  setPaymentKeys: (method: PaymentMethodName, credentials: Record<string, string>) =>
    call<SystemPaymentMethod>("PUT", `/services/nexxpay/methods/${method}/keys`, { credentials }),
  removePaymentKeys: (method: PaymentMethodName) =>
    call<SystemPaymentMethod>("DELETE", `/services/nexxpay/methods/${method}/keys`),
  testPaymentKeys: (method: PaymentMethodName) =>
    call<PaymentKeysTest>("POST", `/services/nexxpay/methods/${method}/keys/test`),
  setPaymentRates: (method: PaymentMethodName, providerRateBps: number, defaultRateBps: number) =>
    call<SystemPaymentMethod>("PUT", `/services/nexxpay/methods/${method}/rates`, { providerRateBps, defaultRateBps }),
  platformPaymentRates: (slug: string) =>
    call<PlatformPaymentRate[]>("GET", `/services/nexxpay/platforms/${encodeURIComponent(slug)}/rates`),
  setPlatformPaymentRate: (slug: string, method: PaymentMethodName, rateBps: number | null) =>
    call<PlatformPaymentRate>("PUT", `/services/nexxpay/platforms/${encodeURIComponent(slug)}/methods/${method}/rate`, { rateBps }),
  payments: (filter: SystemPaymentFilter, page: number, size = 25) =>
    call<SystemPaymentPage>("GET", `/services/nexxpay/payments?${query(filter, { page, size })}`),
  paymentSummary: (filter: SystemPaymentFilter, groupBy: PaymentGroupBy) =>
    call<SystemPaymentSummary>("GET", `/services/nexxpay/payments/summary?${query(filter, { groupBy })}`),
  paymentEvents: (id: number) => call<SystemPaymentEvent[]>("GET", `/services/nexxpay/payments/${id}/events`),

  notifyConfig: () => call<NotifyConfigSnapshot>("GET", "/services/nexxnotify/config"),
  setNotifyChannel: (channel: NotifyChannel, enabled: boolean) =>
    call<unknown>("PUT", `/services/nexxnotify/channels/${channel}`, { enabled }),
  saveNotifyProfile: (profile: NotifyProfile) =>
    call<unknown>("POST", "/services/nexxnotify/profiles", {
      id: profile.id || undefined,
      channel: profile.channel.toUpperCase(),
      provider: profile.provider,
      name: profile.name,
      config: profile.config,
      enabled: profile.enabled,
      isDefault: profile.is_default,
    }),
  deleteNotifyProfile: (id: string) => call<unknown>("DELETE", `/services/nexxnotify/profiles/${encodeURIComponent(id)}`),
  /** With profileId, tests that saved provider (even disabled, before its channel is on); else the one a real send uses. */
  testSend: (channel: NotifyChannel, to: string, profileId?: string) =>
    call<NotifyTestResult>("POST", "/services/nexxnotify/test-send", {
      channel, to, profileId, subject: "NexxNotify test", body: `NexxNotify ${notifyApiName(channel)} test`,
    }),
};
