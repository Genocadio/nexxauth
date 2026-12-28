import { Mail, MessageSquare, Phone, Smartphone, type LucideIcon } from "lucide-react";
import type { Schemas } from "@/types/schema";

/** A NexxNotify channel as the backend names it (EMAIL, SMS, ...). */
export type NotifyChannel = Schemas["PlatformNotifyChannelResponse"]["channel"];

export const NOTIFY_CHANNELS: readonly NotifyChannel[] = ["EMAIL", "SMS", "WHATSAPP", "PUSH"];

export const CHANNEL_META: Record<NotifyChannel, { label: string; icon: LucideIcon; description: string }> = {
  EMAIL: { label: "Email", icon: Mail, description: "Transactional emails, codes and verification links." },
  SMS: { label: "SMS", icon: Phone, description: "Text messages and codes." },
  WHATSAPP: { label: "WhatsApp", icon: MessageSquare, description: "WhatsApp messages and templates." },
  PUSH: { label: "Push (FCM)", icon: Smartphone, description: "Mobile and web push notifications." },
};

export type NotifyChannelAvailabilityResponse = Schemas["NotifyChannelAvailabilityResponse"];
/** Why a channel cannot send (see the backend's NotifyChannelBlock). */
export type NotifyChannelBlock = NonNullable<NotifyChannelAvailabilityResponse["blocked"]>;

const BLOCK_REASONS: Record<NotifyChannelBlock, string> = {
  NEXXNOTIFY_NOT_CONFIGURED: "NexxNotify is not set up for this installation",
  NEXXNOTIFY_OFF_FOR_PLATFORM: "the system owner switched NexxNotify off for this platform",
  NOT_ALLOWED: "the system owner has not allowed it for this platform",
  OFF_FOR_PLATFORM: "it is switched off for this platform",
  NEXXNOTIFY_UNREACHABLE: "NexxNotify is not answering",
  NOT_SET_UP: "it is not set up in NexxNotify (no provider, or switched off)",
};

/** A sentence-case reason a channel cannot send, e.g. "Email is off: it is switched off for this platform". */
export function blockReason(channel: NotifyChannel, block: NotifyChannelBlock): string {
  return `${CHANNEL_META[channel].label} is unavailable: ${BLOCK_REASONS[block]}`;
}

/** The block on `channel` from an availability list, null when it can send; undefined while unknown. */
export function channelBlock(
  list: NotifyChannelAvailabilityResponse[] | undefined,
  channel: NotifyChannel,
): NotifyChannelBlock | null | undefined {
  if (!list) return undefined;
  const entry = list.find((c) => c.channel === channel);
  return entry ? (entry.blocked ?? null) : null;
}

/** The channel's name on NexxNotify's own API (email, sms, ...). */
export function notifyApiName(channel: NotifyChannel): string {
  return channel.toLowerCase();
}
