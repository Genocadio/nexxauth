"use client";

import { Check, ChevronsUpDown, Plus } from "lucide-react";
import Link from "next/link";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { useSwitchPlatform } from "@/hooks/use-auth";
import { platformSlugOf, platformsOf } from "@/store/authSlice";
import { selectPlatformSession, useAppSelector } from "@/store/store";

function roleLabel(role: string): string {
  return role === "SUPER_USER" ? "Super user" : "Read only";
}

/** Top-bar switcher between the platforms this account belongs to, with the current role. */
export function PlatformSwitcher() {
  const session = useAppSelector(selectPlatformSession);
  const switchPlatform = useSwitchPlatform();
  const platforms = platformsOf(session);
  const activeSlug = platformSlugOf(session);
  const active = platforms.find((platform) => platform.slug === activeSlug);
  if (!active) return null;

  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <button
          type="button"
          className="inline-flex min-h-9 max-w-[240px] items-center gap-2 rounded-lg border bg-muted px-2.5 text-foreground transition-colors hover:bg-accent"
        >
          <span className="truncate text-[13px] font-medium">{active.name}</span>
          <span className="hidden font-mono text-[11px] text-muted-foreground sm:inline">{roleLabel(active.role)}</span>
          <ChevronsUpDown className="size-3.5 shrink-0 text-muted-foreground" aria-hidden="true" />
        </button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="start" className="w-64">
        <DropdownMenuLabel className="text-[11px] font-medium text-muted-foreground">Platforms</DropdownMenuLabel>
        {platforms.map((platform) => (
          <DropdownMenuItem
            key={platform.slug}
            onClick={() => platform.slug !== activeSlug && switchPlatform(platform.slug)}
            className="justify-between"
          >
            <span className="min-w-0">
              <span className="block truncate text-[13px] font-medium">{platform.name}</span>
              <span className="block truncate font-mono text-[11px] text-muted-foreground">
                {platform.slug} · {roleLabel(platform.role)}
              </span>
            </span>
            {platform.slug === activeSlug ? <Check className="size-3.5 shrink-0" /> : null}
          </DropdownMenuItem>
        ))}
        <DropdownMenuSeparator />
        <DropdownMenuItem asChild>
          <Link href="/start">
            <Plus /> Create platform
          </Link>
        </DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
  );
}
