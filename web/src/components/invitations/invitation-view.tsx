"use client";

import Link from "next/link";
import { useQuery } from "@tanstack/react-query";
import { Loader2 } from "lucide-react";
import { invitationApi } from "@/api/platform";
import { AuthShell } from "@/components/auth/auth-shell";
import { InviteeProgress } from "@/components/setup/journey-progress";
import { RoleBadge } from "@/components/shared/status-badge";
import { Button } from "@/components/ui/button";
import { useIsClient } from "@/hooks/use-is-client";
import { useAcceptInvitation, useDeclineInvitation, usePlatformLogout } from "@/hooks/use-auth";
import { formatDate } from "@/lib/constants";
import { selectPlatformSession, useAppSelector } from "@/store/store";
import { getErrorMessage } from "@/types/errors";
import type { InvitationPreviewResponse } from "@/types/api";

/**
 * An invitation link: shows what it is for, then — signed in with the
 * invited email — lets the person join or decline. Anyone else is asked to
 * sign in or sign up with that email.
 */
export function InvitationView({ token }: { token: string }) {
  const mounted = useIsClient();
  const preview = useQuery({
    queryKey: ["invitation", token],
    queryFn: () => invitationApi.preview(token),
    retry: false,
  });

  if (!mounted || preview.isLoading) {
    return (
      <AuthShell title="Invitation" subtitle="Checking your invitation…">
        <div className="flex justify-center py-6">
          <Loader2 className="h-5 w-5 animate-spin text-muted-foreground" />
        </div>
      </AuthShell>
    );
  }
  if (!preview.data) {
    return (
      <AuthShell
        title="Invitation unavailable"
        subtitle={getErrorMessage(preview.error)}
        footer={<Link href="/login" className="font-medium text-primary hover:underline">Go to sign in</Link>}
      >
        <p className="text-sm text-muted-foreground">
          Invitation links work once and expire after 7 days. Ask the platform admin to send a new one.
        </p>
      </AuthShell>
    );
  }
  return <InvitationAnswer token={token} invitation={preview.data} />;
}

function InvitationAnswer({ token, invitation }: { token: string; invitation: InvitationPreviewResponse }) {
  const session = useAppSelector(selectPlatformSession);
  const accept = useAcceptInvitation(token);
  const decline = useDeclineInvitation(token);
  const here = `/invite/${token}`;
  const withEmail = `email=${encodeURIComponent(invitation.email)}&next=${encodeURIComponent(here)}`;
  const logout = usePlatformLogout(`/login?${withEmail}`);
  const pending = accept.isPending || decline.isPending;

  return (
    <AuthShell
      progress={<InviteeProgress current={session ? "Join" : "Invitation"} />}
      title={`Join ${invitation.platformName}`}
      subtitle={`${invitation.invitedBy ?? "A platform admin"} invited ${invitation.email}.`}
    >
      <div className="space-y-5">
        <div className="flex items-center justify-between rounded-lg border p-3 text-sm">
          <span className="text-muted-foreground">Your role</span>
          <RoleBadge role={invitation.role} />
        </div>
        <p className="text-xs text-muted-foreground">Expires {formatDate(invitation.expiresAt)}.</p>

        {!session ? (
          <div className="grid gap-2">
            <Button asChild>
              <Link href={`/register?${withEmail}`}>Create an account to join</Link>
            </Button>
            <Button asChild variant="outline">
              <Link href={`/login?${withEmail}`}>I already have an account</Link>
            </Button>
          </div>
        ) : session.user.email !== invitation.email ? (
          <div className="space-y-3">
            <p className="rounded-md bg-destructive/10 px-3 py-2 text-sm text-destructive">
              You&apos;re signed in as {session.user.email}. This invitation can only be accepted by{" "}
              {invitation.email}.
            </p>
            <Button variant="outline" className="w-full" onClick={() => logout.mutate()}>
              Sign out and switch account
            </Button>
          </div>
        ) : (
          <div className="grid gap-2 sm:grid-cols-2">
            <Button onClick={() => accept.mutate()} disabled={pending}>
              {accept.isPending ? <Loader2 className="animate-spin" /> : null}
              Join platform
            </Button>
            <Button variant="outline" onClick={() => decline.mutate()} disabled={pending}>
              {decline.isPending ? <Loader2 className="animate-spin" /> : null}
              Decline
            </Button>
          </div>
        )}
      </div>
    </AuthShell>
  );
}
