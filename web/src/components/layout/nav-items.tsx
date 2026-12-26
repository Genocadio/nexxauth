"use client";

import { Boxes, Building2, FileText, LayoutDashboard, Users, type LucideIcon } from "lucide-react";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { cn } from "@/lib/utils";

export interface NavItem {
  href: string;
  label: string;
  /** A shorter label for the mobile bottom bar. */
  shortLabel: string;
  icon: LucideIcon;
}

/** The console's sections. An organisation's own pages are tabs on its page, not sidebar entries. */
export const CONSOLE_NAV: NavItem[] = [
  { href: "/console/overview", label: "Dashboard", shortLabel: "Home", icon: LayoutDashboard },
  { href: "/console/organisations", label: "Organisations", shortLabel: "Orgs", icon: Building2 },
  { href: "/console/services", label: "Platform services", shortLabel: "Services", icon: Boxes },
  { href: "/console/users", label: "Platform members", shortLabel: "Members", icon: Users },
  { href: "/console/logs", label: "Audit log", shortLabel: "Audit", icon: FileText },
];

export function isNavActive(pathname: string, href: string): boolean {
  return pathname === href || pathname.startsWith(`${href}/`);
}

/** The sidebar's links; collapsed, they show only icons, with the label as a tooltip. */
export function SidebarNav({ collapsed }: { collapsed: boolean }) {
  const pathname = usePathname();
  return (
    <nav aria-label="Console navigation" className="flex flex-col gap-1">
      {!collapsed ? <span className="mb-1 px-3 text-[10px] font-semibold uppercase tracking-wider text-muted-foreground/70">Platform</span> : null}
      {CONSOLE_NAV.map((item) => {
        const Icon = item.icon;
        const active = isNavActive(pathname, item.href);
        return (
          <Link
            key={item.href}
            href={item.href}
            aria-current={active ? "page" : undefined}
            aria-label={collapsed ? item.label : undefined}
            className={cn(
              "group/nav relative flex min-h-[42px] items-center whitespace-nowrap rounded-lg transition-colors",
              collapsed ? "justify-center px-0" : "gap-3 px-3",
              active
                ? "bg-accent font-medium text-foreground"
                : "text-muted-foreground hover:bg-muted hover:text-foreground",
            )}
          >
            <Icon className="size-4 shrink-0" aria-hidden="true" />
            {collapsed ? (
              <span
                role="tooltip"
                className="pointer-events-none absolute left-full top-1/2 z-50 ml-2.5 -translate-y-1/2 -translate-x-1 whitespace-nowrap rounded-md bg-primary px-2.5 py-1.5 text-[12px] font-medium text-primary-foreground opacity-0 shadow-md transition-all duration-150 group-hover/nav:translate-x-0 group-hover/nav:opacity-100 group-focus-visible/nav:translate-x-0 group-focus-visible/nav:opacity-100"
              >
                {item.label}
              </span>
            ) : (
              <span className="truncate text-[14px]">{item.label}</span>
            )}
          </Link>
        );
      })}
    </nav>
  );
}

/** The mobile bottom bar: the main sections, icon above label. */
export function MobileNav() {
  const pathname = usePathname();
  return (
    <nav
      aria-label="Mobile navigation"
      className="fixed inset-x-0 bottom-0 z-30 flex border-t bg-card md:hidden"
      style={{ paddingBottom: "env(safe-area-inset-bottom)" }}
    >
      {CONSOLE_NAV.map((item) => {
        const Icon = item.icon;
        const active = isNavActive(pathname, item.href);
        return (
          <Link
            key={item.href}
            href={item.href}
            aria-current={active ? "page" : undefined}
            className={cn(
              "flex min-h-14 flex-1 flex-col items-center justify-center gap-1 text-[11px]",
              active ? "font-medium text-foreground" : "text-muted-foreground",
            )}
          >
            <Icon className="size-4" aria-hidden="true" />
            {item.shortLabel}
          </Link>
        );
      })}
    </nav>
  );
}
