import type { NotifyConfigSnapshot, NotifyProfile, NotifyProviderCatalog } from "@/api/system";
import { NOTIFY_CHANNELS, notifyApiName, type NotifyChannel } from "@/lib/notify-channels";

/**
 * The system owner's NexxNotify pages: a channel overview, one page per
 * channel with its provider accounts, and one page per provider account.
 * These are the rules those pages share.
 */

/** The channel a route segment names ("email", "sms", ...), or null. */
export function channelFromParam(param: string): NotifyChannel | null {
  return NOTIFY_CHANNELS.find((c) => notifyApiName(c) === param.toLowerCase()) ?? null;
}

/** Where each level lives. */
export const notifyPaths = {
  overview: "/system/nexxnotify",
  channel: (channel: NotifyChannel) => `/system/nexxnotify/${notifyApiName(channel)}`,
  provider: (channel: NotifyChannel, id: string) =>
    `/system/nexxnotify/${notifyApiName(channel)}/providers/${encodeURIComponent(id)}`,
  newProvider: (channel: NotifyChannel) => `/system/nexxnotify/${notifyApiName(channel)}/providers/new`,
};

/** How a channel stands: on and sending, off, or not set up (nothing can send it yet). */
export type ChannelState = "on" | "off" | "not-set-up";

export interface ChannelSummary {
  channel: NotifyChannel;
  state: ChannelState;
  on: boolean;
  /** A stored provider or NexxNotify's own environment can send it. */
  hasProvider: boolean;
  providers: NotifyProfile[];
  /** The account that sends: the enabled default, else the first enabled one. */
  sender: NotifyProfile | null;
}

export function channelSummary(config: NotifyConfigSnapshot | undefined, channel: NotifyChannel): ChannelSummary {
  const name = notifyApiName(channel);
  const setting = config?.channels.find((c) => c.channel === name);
  const providers = (config?.profiles ?? []).filter((p) => p.channel === name);
  const enabled = providers.filter((p) => p.enabled);
  const sender = enabled.find((p) => p.is_default) ?? enabled[0] ?? null;
  // Older NexxNotify builds do not say; then any stored provider counts.
  const hasProvider = setting?.has_provider ?? enabled.length > 0;
  const on = setting?.enabled ?? false;
  return { channel, state: !hasProvider ? "not-set-up" : on ? "on" : "off", on, hasProvider, providers, sender };
}

/** The provider kinds that can send on `channel`. */
export function providerOptions(catalog: NotifyProviderCatalog[], channel: NotifyChannel): NotifyProviderCatalog[] {
  return catalog.filter((p) => p.channels.includes(notifyApiName(channel)));
}

/** A new, unsaved account of `provider` for `channel`; the first account becomes the default. */
export function newProfile(channel: NotifyChannel, provider: NotifyProviderCatalog, isFirst: boolean): NotifyProfile {
  return {
    id: "",
    scope: "global",
    channel: notifyApiName(channel) as NotifyProfile["channel"],
    provider: provider.id,
    name: provider.name,
    config: {},
    enabled: true,
    is_default: isFirst,
  };
}

const SECRET_FIELD = /password|secret|token|key|credentials/i;

const FIELD_LABELS: Record<string, string> = {
  host: "Server host",
  port: "Port",
  security: "Encryption",
  username: "Username",
  password: "Password",
  from: "Send from",
  api_key: "API key",
  api_secret: "API secret",
  account_sid: "Account SID",
  auth_token: "Auth token",
  sender_id: "Sender ID",
  project_id: "Project ID",
  credentials_json: "Service account JSON",
};

/** How a provider setting is shown: its label, whether it is a secret, and a hint. */
export function fieldMeta(field: string, profile: NotifyProfile, channel: NotifyChannel) {
  const secret = SECRET_FIELD.test(field);
  const label = FIELD_LABELS[field] ?? field.replace(/_/g, " ").replace(/^\w/, (c) => c.toUpperCase());
  let placeholder = "";
  if (secret) placeholder = profile.id ? "Stored: leave empty to keep it" : "";
  else if (field === "port" && profile.provider === "smtp")
    placeholder = profile.config?.security === "ssl" ? "465 (default for SSL)" : "587 (default)";
  else if (field === "from") placeholder = channel === "EMAIL" ? "Acme <no-reply@acme.com>" : "+15550001111";
  else if (field === "host") placeholder = "smtp.example.com";
  return { label, secret, placeholder, multiline: field.endsWith("_json") };
}

/** SMTP encryption modes, as NexxNotify names them; empty lets the port decide. */
export const SMTP_SECURITY = [
  { value: "", label: "Default (from the port)" },
  { value: "starttls", label: "STARTTLS / TLS (port 587)" },
  { value: "ssl", label: "SSL / implicit TLS (port 465)" },
] as const;

/** What a test message is sent to, for the channel's address field. */
export function testRecipientHint(channel: NotifyChannel): { label: string; placeholder: string; type: string } {
  switch (channel) {
    case "EMAIL":
      return { label: "Email address", placeholder: "you@example.com", type: "email" };
    case "PUSH":
      return { label: "Device token", placeholder: "FCM registration token", type: "text" };
    default:
      return { label: "Phone number", placeholder: "+15550001111", type: "tel" };
  }
}
