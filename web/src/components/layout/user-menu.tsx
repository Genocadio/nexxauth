"use client";

import { LogOut, Plus, User } from "lucide-react";
import Link from "next/link";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { usePlatformLogout } from "@/hooks/use-auth";
import { selectPlatformSession, useAppSelector } from "@/store/store";
import { fullName } from "@/types/api";

/** The account button: initials, and a menu with profile, new platform and sign-out. */
export function UserMenu() {
  const user = useAppSelector(selectPlatformSession)?.user ?? null;
  const logout = usePlatformLogout();
  const initials = user ? `${user.firstName[0] ?? ""}${user.lastName?.[0] ?? ""}`.toUpperCase() : "";

  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <button
          type="button"
          aria-label="Account menu"
          className="inline-flex size-8 shrink-0 items-center justify-center rounded-full bg-primary text-[12px] font-medium text-primary-foreground transition-opacity hover:opacity-90"
        >
          {initials || "NX"}
        </button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end" className="w-64">
        <DropdownMenuLabel className="font-normal">
          <span className="block truncate text-[13px] font-semibold">{user ? fullName(user) : "…"}</span>
          <span className="block truncate font-mono text-[12px] text-muted-foreground">{user?.email}</span>
        </DropdownMenuLabel>
        <DropdownMenuSeparator />
        <DropdownMenuItem asChild>
          <Link href="/console/profile">
            <User /> Profile &amp; security
          </Link>
        </DropdownMenuItem>
        <DropdownMenuItem asChild>
          <Link href="/start">
            <Plus /> Create platform
          </Link>
        </DropdownMenuItem>
        <DropdownMenuSeparator />
        <DropdownMenuItem variant="destructive" onClick={() => logout.mutate()}>
          <LogOut /> Sign out
        </DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
  );
}
