import { Building2 } from "lucide-react";
import { describe, expect, it } from "vitest";
import { orgSectionItems, orgSlugOfPath, searchConsole, type SearchItem } from "./console-search";

const acme = { name: "Acme", slug: "acme" };
const globex = { name: "Globex", slug: "globex" };
const fixed: SearchItem[] = [
  { id: "orgs", group: "Console", label: "Organisations", icon: Building2, href: "/console/organisations" },
];

describe("orgSectionItems", () => {
  it("names each page with its service", () => {
    const templates = orgSectionItems(acme).find((i) => i.label === "Templates");
    expect(templates).toMatchObject({ group: "Acme", meta: "NexxNotify", href: "/console/organisations/acme?tab=templates" });
  });
});

describe("searchConsole", () => {
  it("lists the current organisation's pages first, and no other organisation's, when nothing is typed", () => {
    const results = searchConsole(fixed, [acme, globex], "acme", "");
    expect(results[0].group).toBe("Acme");
    expect(results.some((r) => r.group === "Globex")).toBe(false);
  });

  it("finds a page in every organisation once typed", () => {
    const results = searchConsole(fixed, [acme, globex], undefined, "templates");
    expect(results.map((r) => r.href)).toEqual([
      "/console/organisations/acme?tab=templates",
      "/console/organisations/globex?tab=templates",
    ]);
  });

  it("matches a service name", () => {
    const results = searchConsole(fixed, [acme], "acme", "nexxnotify");
    expect(results.map((r) => r.label)).toEqual(["Deliveries", "Templates"]);
  });
});

describe("orgSlugOfPath", () => {
  it.each([
    ["/console/organisations/acme", "acme"],
    ["/console/organisations/acme/x", "acme"],
    ["/console/organisations", undefined],
    ["/console/overview", undefined],
  ])("reads %s as %s", (path, slug) => {
    expect(orgSlugOfPath(path)).toBe(slug);
  });
});
