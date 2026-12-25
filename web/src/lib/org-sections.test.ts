import { describe, expect, it } from "vitest";
import { ORG_GROUPS, ORG_SECTIONS, groupOf, orgSectionHref, resolveOrgSection } from "./org-sections";

describe("resolveOrgSection", () => {
  it.each([
    [null, "overview"],
    ["", "overview"],
    ["users", "users"],
    ["settings", "settings"],
    ["services", "overview"],
    ["nonsense", "overview"],
  ])("maps %s to %s", (raw, expected) => {
    expect(resolveOrgSection(raw)).toBe(expected);
  });
});

describe("ORG_GROUPS", () => {
  it("places every section in exactly one group", () => {
    const placed = ORG_GROUPS.flatMap((group) => group.sections.map((s) => s.id));
    expect([...placed].sort()).toEqual([...ORG_SECTIONS].sort());
  });

  it("puts the auth pages under NexxAuth", () => {
    expect(groupOf("sessions").id).toBe("nexxauth");
    expect(groupOf("payments").id).toBe("nexxpay");
  });
});

it("builds a section link from the flat tab parameter", () => {
  expect(orgSectionHref("acme", "keys")).toBe("/console/organisations/acme?tab=keys");
});
