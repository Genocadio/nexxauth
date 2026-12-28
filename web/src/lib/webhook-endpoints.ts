import type { Schemas } from "@/types/schema";

export type WebhookEndpoint = Schemas["WebhookEndpointResponse"];
export type WebhookEndpoints = Schemas["WebhookEndpointsResponse"];
export type WebhookEndpointRequest = Schemas["WebhookEndpointRequest"];
export type WebhookEventGroup = WebhookEndpoint["groups"][number];

/** The event groups an endpoint can subscribe to, in display order. */
export const WEBHOOK_GROUPS: readonly { group: WebhookEventGroup; label: string; hint: string }[] = [
  { group: "USERS", label: "Users", hint: "Sign-ins, revoked sessions, new devices, account and two-step changes" },
  { group: "STEPS", label: "Steps", hint: "Steps a user must or should take: required, completed, removed" },
  { group: "PAYMENTS", label: "Payments", hint: "Payment results and reviews" },
  { group: "NOTIFICATIONS", label: "Notifications", hint: "Delivery reports of codes and messages sent" },
];

export function groupLabel(group: WebhookEventGroup): string {
  return WEBHOOK_GROUPS.find((g) => g.group === group)?.label ?? group;
}

/** The other endpoints (not {@code selfId}) that already get {@code group}. */
export function groupTakenBy(endpoints: readonly WebhookEndpoint[], group: WebhookEventGroup, selfId?: number): string[] {
  return endpoints.filter((e) => e.id !== selfId && e.groups.includes(group)).map((e) => e.name);
}

/** Why {@code group} cannot be chosen for this endpoint, or null when it can. */
export function groupBlockedReason(
  list: WebhookEndpoints,
  group: WebhookEventGroup,
  selfId?: number,
): string | null {
  const others = groupTakenBy(list.endpoints, group, selfId);
  return others.length >= list.maxPerGroup
    ? `Already sent to ${list.maxPerGroup} endpoints (${others.join(", ")})`
    : null;
}

/** Whether another endpoint may be added. */
export function canAddEndpoint(list: WebhookEndpoints): boolean {
  return list.endpoints.length < list.maxEndpoints;
}
