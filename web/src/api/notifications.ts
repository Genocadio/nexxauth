import { get } from "@/lib/api-client";
import { endpoints } from "@/lib/endpoints";

export type NotificationStatus = "SENT" | "DELIVERED" | "FAILED";
export type NotificationFailureCode = "SERVICE_UNAVAILABLE" | "REJECTED" | "NOT_DELIVERED";
export type NotificationChannel = "EMAIL" | "SMS";
export type NotificationPurpose =
  | "EMAIL_VERIFICATION"
  | "PHONE_VERIFICATION"
  | "PASSWORD_RESET"
  | "LOGIN_OTP"
  | "TWO_FACTOR";

/** One code or link sent on a tenant's behalf. SENT: the provider accepted it (many never confirm delivery). */
export type NotificationDelivery = {
  id: number;
  purpose: NotificationPurpose;
  channel: NotificationChannel;
  delivery: "OTP" | "LINK";
  recipient: string;
  status: NotificationStatus;
  failureCode: NotificationFailureCode | null;
  failureReason: string | null;
  createdAt: string;
  updatedAt: string;
};

export type NotificationDeliveryPage = { content: NotificationDelivery[]; totalElements: number };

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
