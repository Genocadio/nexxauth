"use client";

import { ArrowRight, Building2 } from "lucide-react";
import Link from "next/link";
import { InviteeProgress } from "@/components/setup/journey-progress";
import { RoleBadge } from "@/components/shared/status-badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { useOrganisations, usePlatform, usePlatformRole, usePlatformSlug } from "@/hooks/queries";
import { orgSectionHref } from "@/lib/org-sections";
import { ROLE_META } from "@/types/enums";

/**
 * The invitee journey's last step: someone who joined a platform rather than
 * creating one. There is nothing to set up; it says what they can do here
 * and where to start.
 */
export default function WelcomePage() {
  const platform = usePlatform();
  const role = usePlatformRole();
  const slug = usePlatformSlug();
  const organisations = useOrganisations();
  const canManage = role === "SUPER_USER";
  const orgs = organisations.data ?? [];

  return (
    <div className="mx-auto max-w-2xl space-y-6 py-6">
      <InviteeProgress current="Start" />
      <div className="space-y-2">
        <h1 className="text-2xl font-semibold tracking-tight">Welcome to {platform.data?.name ?? slug}</h1>
        <div className="flex flex-wrap items-center gap-2 text-sm text-muted-foreground">
          You joined as {role ? <RoleBadge role={role} /> : null}
          {role ? <span>{ROLE_META[role].description}.</span> : null}
        </div>
      </div>

      <Card>
        <CardHeader>
          <CardTitle className="text-base">Where to start</CardTitle>
          <CardDescription>
            Work happens inside an organisation: each one has its own NexxAuth, NexxNotify and NexxPay tabs.
            {canManage ? " Platform-wide settings are under Platform services." : " You can look at everything but not change it."}
          </CardDescription>
        </CardHeader>
        <CardContent className="space-y-2">
          {organisations.isLoading ? <p className="text-sm text-muted-foreground">Loading organisations…</p> : null}
          {orgs.map((org) => (
            <Link
              key={org.id}
              href={orgSectionHref(org.slug, "overview")}
              className="flex items-center justify-between rounded-lg border p-3 text-sm transition-colors hover:bg-muted"
            >
              <span className="flex items-center gap-2">
                <Building2 className="h-4 w-4 text-muted-foreground" aria-hidden="true" />
                <span className="font-medium">{org.name}</span>
                <span className="font-mono text-xs text-muted-foreground">{org.slug}</span>
              </span>
              <ArrowRight className="h-4 w-4 text-muted-foreground" aria-hidden="true" />
            </Link>
          ))}
          {organisations.isSuccess && orgs.length === 0 ? (
            canManage && slug ? (
              <Button asChild>
                <Link href={`/console/onboarding/${slug}?step=organisation`}>Set up the first organisation</Link>
              </Button>
            ) : (
              <p className="text-sm text-muted-foreground">No organisations yet. A super user will add them.</p>
            )
          ) : null}
        </CardContent>
      </Card>

      <div className="flex justify-end">
        <Button asChild variant="outline">
          <Link href="/console/overview">Go to the dashboard</Link>
        </Button>
      </div>
    </div>
  );
}
