import { del, get, patch, post } from "@/lib/api-client";
import { endpoints } from "@/lib/endpoints";
import type { WebhookEndpoint, WebhookEndpointRequest, WebhookEndpoints } from "@/lib/webhook-endpoints";
import type { Schemas } from "@/types/schema";

/** One event posted to the organisation's receiver, and how its attempts went. */
export type WebhookDelivery = Schemas["WebhookDeliveryResponse"];
export type WebhookStatus = WebhookDelivery["status"];
export type WebhookDeliveryPage = Schemas["PageResponseWebhookDeliveryResponse"];
export type WebhookEvents = Schemas["WebhookEventsResponse"];

export interface WebhookDeliveryFilter {
  status?: WebhookStatus;
  endpointId?: number;
  page: number;
  size: number;
}

export const webhooksApi = {
  deliveries: (platformSlug: string, organisationId: number, filter: WebhookDeliveryFilter) => {
    const params = new URLSearchParams({ page: String(filter.page), size: String(filter.size) });
    if (filter.status) params.set("status", filter.status);
    if (filter.endpointId !== undefined) params.set("endpointId", String(filter.endpointId));
    return get<WebhookDeliveryPage>(`${endpoints.webhooks(platformSlug, organisationId).deliveries}?${params}`, "platform");
  },

  /** A single delivery, with the exact body that was sent. */
  delivery: (platformSlug: string, organisationId: number, deliveryId: number) =>
    get<WebhookDelivery>(endpoints.webhooks(platformSlug, organisationId).delivery(deliveryId), "platform"),

  redeliver: (platformSlug: string, organisationId: number, deliveryId: number) =>
    post<WebhookDelivery>(endpoints.webhooks(platformSlug, organisationId).redeliver(deliveryId), undefined, "platform"),

  sendTest: (platformSlug: string, organisationId: number) =>
    post<WebhookDelivery>(endpoints.webhooks(platformSlug, organisationId).test, undefined, "platform"),

  /** Every event, its group and its data fields. */
  events: (platformSlug: string, organisationId: number) =>
    get<WebhookEvents>(endpoints.webhooks(platformSlug, organisationId).events, "platform"),

  endpoints: (platformSlug: string, organisationId: number) =>
    get<WebhookEndpoints>(endpoints.webhooks(platformSlug, organisationId).endpoints, "platform"),

  addEndpoint: (platformSlug: string, organisationId: number, body: WebhookEndpointRequest) =>
    post<WebhookEndpoint>(endpoints.webhooks(platformSlug, organisationId).endpoints, body, "platform"),

  updateEndpoint: (platformSlug: string, organisationId: number, endpointId: number, body: WebhookEndpointRequest) =>
    patch<WebhookEndpoint>(endpoints.webhooks(platformSlug, organisationId).endpoint(endpointId), body, "platform"),

  removeEndpoint: (platformSlug: string, organisationId: number, endpointId: number) =>
    del<void>(endpoints.webhooks(platformSlug, organisationId).endpoint(endpointId), "platform"),

  testEndpoint: (platformSlug: string, organisationId: number, endpointId: number) =>
    post<WebhookDelivery>(endpoints.webhooks(platformSlug, organisationId).endpointTest(endpointId), undefined, "platform"),
};
