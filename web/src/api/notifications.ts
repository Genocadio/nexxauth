import type { Schemas } from "@/types/schema";
import { get } from "@/lib/api-client";
import { endpoints } from "@/lib/endpoints";

export type NotificationStatus = Schemas["NotificationDeliveryResponse"]["status"];
export type NotificationFailureCode = NonNullable<Schemas["NotificationDeliveryResponse"]["failureCode"]>;
export type NotificationChannel = Schemas["NotificationDeliveryResponse"]["channel"];
export type NotificationPurpose = Schemas["NotificationDeliveryResponse"]["purpose"];

/** One code or link sent on a tenant's behalf. SENT: the provider accepted it (many never confirm delivery). */
export type NotificationDelivery = Schemas["NotificationDeliveryResponse"];

export type NotificationDeliveryPage = Schemas["PageResponseNotificationDeliveryResponse"];

export type NotificationFilter = { status?: NotificationStatus };

export const notificationsApi = {
  deliveries: (platformSlug: string, organisationId: number, filter: NotificationFilter) => {
    const params = new URLSearchParams({ size: "50" });
    if (filter.status) params.set("status", filter.status);
    return get<NotificationDeliveryPage>(
      `${endpoints.organisations(platformSlug).notifications(organisationId)}?${params}`,
      "platform",
    );
  },
};
