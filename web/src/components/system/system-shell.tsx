"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { LogOut } from "lucide-react";
import { systemApi } from "@/api/system";
import { ThemeToggle } from "@/components/layout/theme-toggle";
import { NexxBrand } from "@/components/shared/nexx-logo";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { useReturnToSignInWhenExpired, useSystemMe } from "@/hooks/use-system";
import { cn } from "@/lib/utils";

const NAV = [
  { href: "/system", label: "Platforms" },
  { href: "/system/nexxnotify", label: "NexxNotify" },
  { href: "/system/nexxpay", label: "NexxPay" },
  { href: "/system/nexxpay/payments", label: "Payments" },
];

/** The system owner console's frame: its own header, apart from any platform's console. */
export function SystemShell({ children }: { children: React.ReactNode }) {
  const pathname = usePathname();
  const router = useRouter();
  const me = useSystemMe();
  useReturnToSignInWhenExpired();

  const signOut = async () => {
    await systemApi.signOut().catch(() => undefined);
    router.replace("/system/sign-in");
  };

  return (
    <div className="min-h-dvh">
      <header className="sticky top-0 z-20 border-b bg-background/90 backdrop-blur">
        <div className="mx-auto flex h-14 max-w-6xl items-center gap-4 px-4">
          <Link href="/system" className="flex items-center gap-2">
            <NexxBrand size={22} />
            <Badge variant="secondary">System</Badge>
          </Link>
          <nav className="flex items-center gap-1" aria-label="System owner">
            {NAV.map((item) => {
              // The longest entry that matches wins (Payments over NexxPay on /system/nexxpay/payments).
              const matches = (href: string) => href === "/system"
                ? pathname === "/system" || pathname.startsWith("/system/platforms")
                : pathname === href || pathname.startsWith(`${href}/`);
              const active = matches(item.href)
                && !NAV.some((other) => other.href.length > item.href.length && matches(other.href));
              return (
                <Link key={item.href} href={item.href} aria-current={active ? "page" : undefined}
                  className={cn("rounded-md px-3 py-1.5 text-sm", active ? "bg-muted font-medium" : "text-muted-foreground hover:text-foreground")}>
                  {item.label}
                </Link>
              );
            })}
          </nav>
          <div className="ml-auto flex items-center gap-2">
            <span className="hidden text-sm text-muted-foreground sm:inline">{me.data?.email}</span>
            <ThemeToggle />
            <Button variant="ghost" size="sm" onClick={() => void signOut()}>
              <LogOut className="h-4 w-4" aria-hidden="true" /> Sign out
            </Button>
          </div>
        </div>
      </header>
      <main className="mx-auto max-w-6xl space-y-6 px-4 py-8">{children}</main>
    </div>
  );
}
