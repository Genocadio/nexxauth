import type { WebhookStatus } from "@/api/webhooks";

export const WEBHOOK_STATUS_VARIANT = {
  DELIVERED: "default",
  PENDING: "secondary",
  FAILED: "destructive",
} as const satisfies Record<WebhookStatus, "default" | "secondary" | "destructive">;

export const WEBHOOK_STATUS_HINT: Record<WebhookStatus, string> = {
  PENDING: "Waiting for its first or next attempt",
  DELIVERED: "Your receiver answered 2xx",
  FAILED: "Every attempt failed, or there was no receiver",
};
