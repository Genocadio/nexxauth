import {
  AppWindow,
  BellRing,
  CreditCard,
  FileText,
  Fingerprint,
  KeyRound,
  Layers,
  LayoutGrid,
  LockKeyhole,
  Settings,
  ShieldCheck,
  Users,
  Webhook,
  type LucideIcon,
} from "lucide-react";

/**
 * An organisation's page is split by service: each `?tab=` value is one
 * section, and each section belongs to exactly one group, so every setting has
 * one home. Platform-wide configuration lives under Platform services, never
 * here. The flat `?tab=` values stay the URL contract so links keep working.
 */
export const ORG_SECTIONS = [
  "overview",
  "users",
  "roles",
  "fields",
  "sessions",
  "keys",
  "security",
  "notifications",
  "templates",
  "payments",
  "clients",
  "webhooks",
  "settings",
] as const;

export type OrgSection = (typeof ORG_SECTIONS)[number];

export interface OrgSectionTab {
  id: OrgSection;
  label: string;
  icon: LucideIcon;
}

export interface OrgGroup {
  id: string;
  label: string;
  icon: LucideIcon;
  /** The group's sections; a group with one section shows no sub-tabs. */
  sections: OrgSectionTab[];
}

export const ORG_GROUPS: OrgGroup[] = [
  { id: "overview", label: "Overview", icon: LayoutGrid, sections: [{ id: "overview", label: "Overview", icon: LayoutGrid }] },
  {
    id: "nexxauth",
    label: "NexxAuth",
    icon: ShieldCheck,
    sections: [
      { id: "users", label: "Users", icon: Users },
      { id: "roles", label: "Roles", icon: ShieldCheck },
      { id: "fields", label: "Fields", icon: Layers },
      { id: "sessions", label: "Sessions", icon: Fingerprint },
      { id: "keys", label: "Keys", icon: KeyRound },
      { id: "security", label: "Sign-in & security", icon: LockKeyhole },
    ],
  },
  {
    id: "nexxnotify",
    label: "NexxNotify",
    icon: BellRing,
    sections: [
      { id: "notifications", label: "Deliveries", icon: BellRing },
      { id: "templates", label: "Templates", icon: FileText },
    ],
  },
  { id: "nexxpay", label: "NexxPay", icon: CreditCard, sections: [{ id: "payments", label: "Payments", icon: CreditCard }] },
  { id: "clients", label: "Clients", icon: AppWindow, sections: [{ id: "clients", label: "Clients", icon: AppWindow }] },
  {
    id: "settings",
    label: "Settings",
    icon: Settings,
    sections: [
      { id: "webhooks", label: "Webhooks", icon: Webhook },
      { id: "settings", label: "General", icon: Settings },
    ],
  },
];

/** Older links used `?tab=services`; the services summary now lives on the overview. */
const ALIASES: Record<string, OrgSection> = { services: "overview" };

/** The section a `?tab=` value names, or the overview when it names none. */
export function resolveOrgSection(raw: string | null): OrgSection {
  if (!raw) return "overview";
  if (raw in ALIASES) return ALIASES[raw];
  return (ORG_SECTIONS as readonly string[]).includes(raw) ? (raw as OrgSection) : "overview";
}

export function groupOf(section: OrgSection): OrgGroup {
  const group = ORG_GROUPS.find((g) => g.sections.some((s) => s.id === section));
  if (!group) throw new Error(`No group holds the section "${section}"`);
  return group;
}

/** Where a section sits, outermost first: the service, then the page when the service has several. */
export function orgSectionTrail(section: OrgSection): string[] {
  const group = groupOf(section);
  if (group.sections.length === 1) return [group.label];
  const page = group.sections.find((s) => s.id === section);
  return page ? [group.label, page.label] : [group.label];
}

export function orgSectionHref(organisationSlug: string, section: OrgSection): string {
  return `/console/organisations/${organisationSlug}?tab=${section}`;
}
