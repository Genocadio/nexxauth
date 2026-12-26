import { describe, expect, it } from "vitest";
import { ORG_GROUPS, ORG_SECTIONS, groupOf, orgSectionHref, orgSectionTrail, resolveOrgSection } from "./org-sections";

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

  it.each([
    ["sessions", "nexxauth"],
    ["security", "nexxauth"],
    ["notifications", "nexxnotify"],
    ["templates", "nexxnotify"],
    ["payments", "nexxpay"],
    ["settings", "settings"],
  ] as const)("puts %s under its service, %s", (section, group) => {
    expect(groupOf(section).id).toBe(group);
  });
});

it("builds a section link from the flat tab parameter", () => {
  expect(orgSectionHref("acme", "keys")).toBe("/console/organisations/acme?tab=keys");
});

describe("orgSectionTrail", () => {
  it.each([
    ["overview", ["Overview"]],
    ["payments", ["NexxPay"]],
    ["users", ["NexxAuth", "Users"]],
    ["templates", ["NexxNotify", "Templates"]],
  ] as const)("names where %s sits", (section, trail) => {
    expect(orgSectionTrail(section)).toEqual(trail);
  });
});
