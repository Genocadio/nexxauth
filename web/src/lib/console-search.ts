import type { LucideIcon } from "lucide-react";
import { ORG_GROUPS, orgSectionHref } from "@/lib/org-sections";

/** One ⌘K result: a page, an organisation or a page inside one. */
export interface SearchItem {
  id: string;
  /** The heading it is listed under: "Console", "Organisations" or an organisation's name. */
  group: string;
  label: string;
  meta?: string;
  icon: LucideIcon;
  href: string;
}

interface OrgRef {
  name: string;
  slug: string;
}

/** Every page of one organisation, labelled with the service it belongs to. */
export function orgSectionItems(org: OrgRef): SearchItem[] {
  return ORG_GROUPS.flatMap((group) =>
    group.sections.map((section) => ({
      id: `${org.slug}:${section.id}`,
      group: org.name,
      label: section.label,
      meta: group.sections.length > 1 ? group.label : undefined,
      icon: section.icon,
      href: orgSectionHref(org.slug, section.id),
    })),
  );
}

/**
 * The results for a query. The organisation being worked in lists its pages
 * up front; other organisations' pages only appear once something is typed,
 * so an empty search stays short.
 */
export function searchConsole(
  fixed: SearchItem[],
  orgs: OrgRef[],
  currentSlug: string | undefined,
  query: string,
): SearchItem[] {
  const needle = query.trim().toLowerCase();
  const current = orgs.find((o) => o.slug === currentSlug);
  const others = needle ? orgs.filter((o) => o !== current).flatMap(orgSectionItems) : [];
  const all = [...(current ? orgSectionItems(current) : []), ...fixed, ...others];
  if (!needle) return all;
  return all.filter((item) =>
    [item.label, item.meta, item.group].some((text) => text?.toLowerCase().includes(needle)),
  );
}

/** The organisation a console path is inside, if any. */
export function orgSlugOfPath(pathname: string): string | undefined {
  return /^\/console\/organisations\/([^/?#]+)/.exec(pathname)?.[1];
}
