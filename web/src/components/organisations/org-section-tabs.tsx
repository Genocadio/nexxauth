import Link from "next/link";
import { ORG_GROUPS, groupOf, orgSectionHref, type OrgSection } from "@/lib/org-sections";
import { cn } from "@/lib/utils";

interface OrgSectionTabsProps {
  organisationSlug: string;
  section: OrgSection;
}

/** Service tabs (Overview, NexxAuth, NexxNotify, NexxPay…) and, inside a service, its pages. */
export function OrgSectionTabs({ organisationSlug, section }: OrgSectionTabsProps) {
  const activeGroup = groupOf(section);
  return (
    <div className="flex flex-col gap-4">
      <nav aria-label="Organisation services" className="flex items-center gap-1 overflow-x-auto border-b">
        {ORG_GROUPS.map((group) => {
          const Icon = group.icon;
          const active = group.id === activeGroup.id;
          return (
            <Link
              key={group.id}
              href={orgSectionHref(organisationSlug, group.sections[0].id)}
              aria-current={active ? "page" : undefined}
              className={cn(
                "inline-flex items-center gap-2 whitespace-nowrap border-b-2 px-3 py-2.5 text-[13px] font-medium transition-colors",
                active
                  ? "border-primary text-foreground"
                  : "border-transparent text-muted-foreground hover:text-foreground",
              )}
            >
              <Icon className="size-3.5" aria-hidden="true" />
              {group.label}
            </Link>
          );
        })}
      </nav>
      {activeGroup.sections.length > 1 ? (
        <nav
          aria-label={`${activeGroup.label} pages`}
          className="inline-flex w-fit max-w-full items-center gap-1 overflow-x-auto rounded-lg border bg-muted p-1"
        >
          {activeGroup.sections.map((tab) => {
            const Icon = tab.icon;
            const active = tab.id === section;
            return (
              <Link
                key={tab.id}
                href={orgSectionHref(organisationSlug, tab.id)}
                aria-current={active ? "page" : undefined}
                className={cn(
                  "inline-flex items-center gap-1.5 whitespace-nowrap rounded-md px-3 py-1.5 text-[13px] font-medium transition-colors",
                  active ? "bg-card text-foreground shadow-sm" : "text-muted-foreground hover:text-foreground",
                )}
              >
                <Icon className="size-3.5" aria-hidden="true" />
                {tab.label}
              </Link>
            );
          })}
        </nav>
      ) : null}
    </div>
  );
}
