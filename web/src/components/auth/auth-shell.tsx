import Link from "next/link";
import { ThemeToggle } from "@/components/layout/theme-toggle";
import { NexxLogo } from "@/components/shared/nexx-logo";

interface AuthShellProps {
  title: string;
  subtitle?: string;
  children: React.ReactNode;
  footer?: React.ReactNode;
  /** Where this page sits in a setup journey, shown above the title. */
  progress?: React.ReactNode;
  /** The brand panel's text; the console's by default. */
  aside?: { heading: string; description: string; label: string };
}

const CONSOLE_ASIDE = {
  heading: "Authentication infrastructure built for every organisation.",
  description: "Manage organisations, end users, API clients, signing keys, notifications and payments from one console.",
  label: "Nexx Console",
};

/** Sign-in, sign-up and invitation pages: a brand panel beside the form, as in the uiplan design. */
export function AuthShell({ title, subtitle, children, footer, progress, aside = CONSOLE_ASIDE }: AuthShellProps) {
  return (
    <div className="grid min-h-dvh grid-cols-1 lg:grid-cols-2">
      <aside className="hidden flex-col justify-between border-r bg-primary p-8 text-primary-foreground lg:flex xl:p-12 dark:bg-sidebar dark:text-foreground">
        <Link href="/" className="inline-flex items-center gap-3 self-start transition-opacity hover:opacity-90">
          <NexxLogo size={28} />
          <span className="text-[16px] font-semibold tracking-tight">Nexx</span>
        </Link>
        <div className="flex max-w-md flex-col gap-3">
          <p className="text-balance text-[36px] font-semibold leading-[44px] tracking-[-0.75px]">
            {aside.heading}
          </p>
          <p className="text-pretty text-[14px] leading-5 opacity-70">
            {aside.description}
          </p>
        </div>
        <div className="flex items-center justify-between opacity-70">
          <span className="text-[12px] font-medium">{aside.label}</span>
          <span className="font-mono text-[13px]">NexxAuth API</span>
        </div>
      </aside>

      <main className="relative flex flex-col items-center justify-center bg-card p-6 lg:p-8 dark:bg-background">
        <div className="absolute right-4 top-4">
          <ThemeToggle />
        </div>
        <div className="flex w-full max-w-md flex-col gap-6">
          <Link href="/" className="inline-flex items-center gap-2 lg:hidden">
            <NexxLogo className="text-primary" />
            <span className="text-[16px] font-semibold">Nexx</span>
          </Link>
          {progress}
          <div className="flex flex-col gap-1">
            <h1 className="text-[24px] font-semibold leading-8 tracking-[-0.4px]">{title}</h1>
            {subtitle ? <p className="text-[13px] text-muted-foreground">{subtitle}</p> : null}
          </div>
          {children}
          {footer ? <p className="text-[13px] text-muted-foreground">{footer}</p> : null}
        </div>
      </main>
    </div>
  );
}

/** The brand panel for an organisation's own users, who sign in to that organisation, not the console. */
export const ORG_PORTAL_ASIDE = {
  heading: "Your organisation account, in one place.",
  description: "Sign in with the account your organisation gave you to manage your profile, password and sessions.",
  label: "Organisation portal",
};
