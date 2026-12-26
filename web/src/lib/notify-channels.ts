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

/** The channel's name on NexxNotify's own API (email, sms, ...). */
export function notifyApiName(channel: NotifyChannel): string {
  return channel.toLowerCase();
}
