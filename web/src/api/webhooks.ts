import { get, post } from "@/lib/api-client";
import { endpoints } from "@/lib/endpoints";
import type { Schemas } from "@/types/schema";

/** One event posted to the organisation's receiver, and how its attempts went. */
export type WebhookDelivery = Schemas["WebhookDeliveryResponse"];
export type WebhookStatus = WebhookDelivery["status"];
export type WebhookDeliveryPage = Schemas["PageResponseWebhookDeliveryResponse"];

export interface WebhookDeliveryFilter {
  status?: WebhookStatus;
  page: number;
  size: number;
}

export const webhooksApi = {
  deliveries: (platformSlug: string, organisationId: number, filter: WebhookDeliveryFilter) => {
    const params = new URLSearchParams({ page: String(filter.page), size: String(filter.size) });
    if (filter.status) params.set("status", filter.status);
    return get<WebhookDeliveryPage>(`${endpoints.webhooks(platformSlug, organisationId).deliveries}?${params}`, "platform");
  },

  /** A single delivery, with the exact body that was sent. */
  delivery: (platformSlug: string, organisationId: number, deliveryId: number) =>
    get<WebhookDelivery>(endpoints.webhooks(platformSlug, organisationId).delivery(deliveryId), "platform"),

  redeliver: (platformSlug: string, organisationId: number, deliveryId: number) =>
    post<WebhookDelivery>(endpoints.webhooks(platformSlug, organisationId).redeliver(deliveryId), undefined, "platform"),

  sendTest: (platformSlug: string, organisationId: number) =>
    post<WebhookDelivery>(endpoints.webhooks(platformSlug, organisationId).test, undefined, "platform"),
};
