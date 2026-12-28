import { describe, expect, it } from "vitest";
import { canAddEndpoint, groupBlockedReason, groupTakenBy, type WebhookEndpoint, type WebhookEndpoints } from "./webhook-endpoints";

function endpoint(id: number, name: string, groups: WebhookEndpoint["groups"]): WebhookEndpoint {
  return { id, name, url: `https://${name}.example.com/h`, groups, enabled: true, createdAt: "2026-01-01T00:00:00Z", failingSince: null, disabledReason: null };
}

const list = (endpoints: WebhookEndpoint[]): WebhookEndpoints => ({ endpoints, maxEndpoints: 5, maxPerGroup: 2 });

describe("webhook endpoint rules", () => {
  const two = list([endpoint(1, "auth", ["USERS", "PAYMENTS"]), endpoint(2, "billing", ["PAYMENTS"])]);

  it("names the other endpoints that get a group", () => {
    expect(groupTakenBy(two.endpoints, "PAYMENTS")).toEqual(["auth", "billing"]);
    expect(groupTakenBy(two.endpoints, "PAYMENTS", 2)).toEqual(["auth"]);
  });

  it("blocks a third endpoint for the same group, but not the endpoints already in it", () => {
    expect(groupBlockedReason(two, "PAYMENTS")).toBe("Already sent to 2 endpoints (auth, billing)");
    expect(groupBlockedReason(two, "PAYMENTS", 1)).toBeNull();
    expect(groupBlockedReason(two, "USERS")).toBeNull();
  });

  it("allows at most five endpoints", () => {
    expect(canAddEndpoint(two)).toBe(true);
    const five = list([1, 2, 3, 4, 5].map((i) => endpoint(i, `e${i}`, ["STEPS"])));
    expect(canAddEndpoint(five)).toBe(false);
  });
});
