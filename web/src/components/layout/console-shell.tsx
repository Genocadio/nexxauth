"use client";

import { useEffect, useState } from "react";
import { PanelLeftClose, PanelLeftOpen, Search } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { ErrorBoundary } from "@/components/shared/error-boundary";
import { NexxLogo } from "@/components/shared/nexx-logo";
import { CommandMenu } from "@/components/layout/command-menu";
import { MobileNav, SidebarNav } from "@/components/layout/nav-items";
import { PlatformSwitcher } from "@/components/layout/platform-switcher";
import { ThemeToggle } from "@/components/layout/theme-toggle";
import { UserMenu } from "@/components/layout/user-menu";
import { useIsClient } from "@/hooks/use-is-client";
import { authApi } from "@/api/auth";
import { platformSlugOf, platformsOf, setPlatformUser } from "@/store/authSlice";
import { selectPlatformSession, useAppDispatch, useAppSelector } from "@/store/store";
import { cn } from "@/lib/utils";

const SIDEBAR_STORAGE_KEY = "console-sidebar-collapsed";

/**
 * Redirects to /login when no platform session exists, and to /start when the
 * account belongs to no platform yet. The account is re-read once per visit
 * so platforms joined, left or removed elsewhere show up (and sessions stored
 * before accounts had several platforms are upgraded).
 */
export function RequirePlatformAuth({ children }: { children: React.ReactNode }) {
  const session = useAppSelector(selectPlatformSession);
  const dispatch = useAppDispatch();
  const router = useRouter();
  const mounted = useIsClient();
  const [synced, setSynced] = useState(false);
  const hasSession = !!session;
  const platformCount = platformsOf(session).length;

  useEffect(() => {
    if (!mounted || !hasSession) return;
    let cancelled = false;
    authApi
      .me()
      .then((me) => {
        if (!cancelled) dispatch(setPlatformUser(me));
      })
      // An expired session is handled by the API client (refresh or sign-out);
      // anything else keeps the stored account and lets the pages show errors.
      .catch(() => undefined)
      .finally(() => {
        if (!cancelled) setSynced(true);
      });
    return () => {
      cancelled = true;
    };
  }, [mounted, hasSession, dispatch]);

  useEffect(() => {
    if (mounted && !session) router.replace("/login");
    else if (synced && platformCount === 0) router.replace("/start");
  }, [mounted, session, synced, platformCount, router]);

  if (!mounted || !session || !synced || platformCount === 0) return null;
  return <>{children}</>;
}

function readCollapsed(): boolean {
  if (typeof window === "undefined") return false;
  try {
    return window.localStorage.getItem(SIDEBAR_STORAGE_KEY) === "true";
  } catch {
    // Storage can be blocked (private mode, policies): start expanded.
    return false;
  }
}

/** Sidebar state, remembered across visits, with ⌘B to toggle it and ⌘K to open search. */
function useShellShortcuts() {
  const [collapsed, setCollapsed] = useState(readCollapsed);
  const [commandOpen, setCommandOpen] = useState(false);

  const toggleCollapsed = () =>
    setCollapsed((prev) => {
      try {
        window.localStorage.setItem(SIDEBAR_STORAGE_KEY, String(!prev));
      } catch {
        // Not remembered when storage is blocked; the toggle still works for this visit.
      }
      return !prev;
    });

  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      if (!(event.metaKey || event.ctrlKey)) return;
      const key = event.key.toLowerCase();
      if (key === "k") setCommandOpen((open) => !open);
      else if (key === "b") toggleCollapsed();
      else return;
      event.preventDefault();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, []);

  return { collapsed, toggleCollapsed, commandOpen, setCommandOpen };
}

function SidebarToggle({ collapsed, onToggle }: { collapsed: boolean; onToggle: () => void }) {
  const label = collapsed ? "Expand sidebar" : "Collapse sidebar";
  return (
    <button
      type="button"
      onClick={onToggle}
      aria-label={label}
      aria-expanded={!collapsed}
      className="group/logo relative inline-flex size-8 shrink-0 items-center justify-center rounded-lg text-primary transition-colors hover:bg-muted"
    >
      <NexxLogo className="transition-all duration-150 group-hover/logo:scale-90 group-hover/logo:opacity-0 group-focus-visible/logo:opacity-0" />
      <span
        aria-hidden="true"
        className="absolute inset-0 flex scale-90 items-center justify-center opacity-0 transition-all duration-150 group-hover/logo:scale-100 group-hover/logo:opacity-100 group-focus-visible/logo:opacity-100"
      >
        {collapsed ? <PanelLeftOpen className="size-[18px]" /> : <PanelLeftClose className="size-[18px]" />}
      </span>
      <span
        role="tooltip"
        className="pointer-events-none absolute left-0 top-full z-50 mt-2 inline-flex items-center gap-1.5 whitespace-nowrap rounded-md bg-primary px-2 py-1 text-[11px] font-medium text-primary-foreground opacity-0 shadow-md transition-opacity duration-150 group-hover/logo:opacity-100"
      >
        {label}
        <kbd className="font-mono text-[10px] opacity-75">⌘B</kbd>
      </span>
    </button>
  );
}

function TopBar({ collapsed, onToggle, onSearch }: { collapsed: boolean; onToggle: () => void; onSearch: () => void }) {
  return (
    <header className="sticky top-0 z-30 flex h-14 items-center justify-between gap-3 border-b bg-card px-4">
      <div className="flex min-w-0 items-center gap-2">
        <span className="hidden md:inline-flex">
          <SidebarToggle collapsed={collapsed} onToggle={onToggle} />
        </span>
        <Link href="/console/organisations" className="flex shrink-0 items-center gap-2 text-primary hover:opacity-80">
          <NexxLogo className="md:hidden" />
          <span className="hidden text-[16px] font-semibold tracking-[-0.1px] sm:inline md:inline">Nexx</span>
        </Link>
        <span aria-hidden="true" className="select-none text-muted-foreground">/</span>
        <PlatformSwitcher />
      </div>
      <div className="flex shrink-0 items-center gap-2">
        <button
          type="button"
          onClick={onSearch}
          aria-label="Open command menu"
          className="inline-flex min-h-9 items-center gap-2 rounded-lg border bg-muted px-2.5 text-muted-foreground transition-colors hover:text-foreground md:px-3"
        >
          <Search className="size-4 shrink-0" aria-hidden="true" />
          <span className="hidden text-[13px] md:inline">Search…</span>
          <kbd className="hidden rounded border bg-card px-1.5 py-0.5 font-mono text-[11px] md:inline">⌘K</kbd>
        </button>
        <ThemeToggle />
        <UserMenu />
      </div>
    </header>
  );
}

/** Shows the active platform's slug at the foot of the sidebar, as uiplan does. */
function PlatformSlugCard() {
  const slug = platformSlugOf(useAppSelector(selectPlatformSession));
  if (!slug) return null;
  return (
    <div className="flex flex-col gap-1 overflow-hidden rounded-lg border bg-muted p-3">
      <span className="whitespace-nowrap text-[11px] font-medium text-muted-foreground">Platform slug</span>
      <span className="truncate font-mono text-[13px]">{slug}</span>
    </div>
  );
}

export function ConsoleShell({ children }: { children: React.ReactNode }) {
  const { collapsed, toggleCollapsed, commandOpen, setCommandOpen } = useShellShortcuts();

  return (
    <div className="flex min-h-dvh flex-col bg-background text-foreground">
      <TopBar collapsed={collapsed} onToggle={toggleCollapsed} onSearch={() => setCommandOpen(true)} />
      <div className="flex min-w-0 flex-1">
        <aside
          className={cn(
            "sticky top-14 z-20 hidden h-[calc(100dvh-3.5rem)] shrink-0 flex-col justify-between border-r bg-sidebar transition-[width,padding] duration-200 md:flex",
            collapsed ? "w-16 p-2" : "w-56 p-3",
          )}
        >
          <SidebarNav collapsed={collapsed} />
          {collapsed ? null : <PlatformSlugCard />}
        </aside>
        <main className="mx-auto w-full min-w-0 max-w-6xl flex-1 px-4 pb-24 pt-8 sm:px-6 md:pb-8">
          <ErrorBoundary>{children}</ErrorBoundary>
        </main>
      </div>
      <MobileNav />
      <CommandMenu open={commandOpen} onOpenChange={setCommandOpen} />
    </div>
  );
}
