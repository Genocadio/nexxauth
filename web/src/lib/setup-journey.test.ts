import { describe, expect, it } from "vitest";
import { INVITEE_JOURNEY, OWNER_JOURNEY, isInvitationReturn, journeyPosition } from "./setup-journey";

describe("isInvitationReturn", () => {
  it.each([
    ["/invite/abc", true],
    ["/console", false],
    ["/start", false],
    [null, false],
    [undefined, false],
  ])("treats %s as an invitation: %s", (next, expected) => {
    expect(isInvitationReturn(next)).toBe(expected);
  });
});

describe("journeyPosition", () => {
  it("places owner and invitee steps in order", () => {
    expect(journeyPosition(OWNER_JOURNEY, "Account")).toBe(0);
    expect(journeyPosition(OWNER_JOURNEY, "Services")).toBe(2);
    expect(journeyPosition(INVITEE_JOURNEY, "Join")).toBe(2);
  });

  it("refuses a step that is not in the journey", () => {
    expect(() => journeyPosition(OWNER_JOURNEY as readonly string[], "Join")).toThrow();
  });
});
