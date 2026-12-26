"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { ORG_GROUPS, groupOf, orgSectionHref, type OrgSection } from "@/lib/org-sections";
import { cn } from "@/lib/utils";

interface OrgSectionTabsProps {
  organisationSlug: string;
  section: OrgSection;
}

/**
 * Service tabs (Overview, NexxAuth, NexxNotify, NexxPay…) and, inside a
 * service, its pages. Phones get two pickers instead, as six tabs and their
 * pages do not fit across a phone and a scrolled-off tab is easily missed.
 */
export function OrgSectionTabs(props: OrgSectionTabsProps) {
  return (
    <>
      <div className="sm:hidden">
        <OrgSectionPickers {...props} />
      </div>
      <div className="hidden sm:block">
        <OrgSectionTabRows {...props} />
      </div>
    </>
  );
}

function OrgSectionPickers({ organisationSlug, section }: OrgSectionTabsProps) {
  const router = useRouter();
  const activeGroup = groupOf(section);
  const go = (next: string) => router.push(orgSectionHref(organisationSlug, next as OrgSection));
  return (
    <div className="grid grid-cols-2 gap-2">
      <Select value={activeGroup.sections[0].id} onValueChange={go}>
        <SelectTrigger aria-label="Service" className="w-full">
          <SelectValue>{activeGroup.label}</SelectValue>
        </SelectTrigger>
        <SelectContent>
          {ORG_GROUPS.map((group) => (
            <SelectItem key={group.id} value={group.sections[0].id}>
              {group.label}
            </SelectItem>
          ))}
        </SelectContent>
      </Select>
      {activeGroup.sections.length > 1 ? (
        <Select value={section} onValueChange={go}>
          <SelectTrigger aria-label={`${activeGroup.label} page`} className="w-full">
            <SelectValue />
          </SelectTrigger>
          <SelectContent>
            {activeGroup.sections.map((tab) => (
              <SelectItem key={tab.id} value={tab.id}>
                {tab.label}
              </SelectItem>
            ))}
          </SelectContent>
        </Select>
      ) : null}
    </div>
  );
}

function OrgSectionTabRows({ organisationSlug, section }: OrgSectionTabsProps) {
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
