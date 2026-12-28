"use client";

import { useState } from "react";
import { systemApi, type SystemPlatformDetail } from "@/api/system";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { EnabledBadge, RoleBadge } from "@/components/shared/status-badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { usePlatformChange } from "@/hooks/use-system";

type Member = SystemPlatformDetail["members"][number];

const TWO_STEP: Record<Member["twoStep"], string> = {
  NONE: "Off",
  EMAIL: "Email code",
  AUTHENTICATOR: "Authenticator app",
};

/** The platform's console accounts; disabling one signs it out of every platform it belongs to. */
export function PlatformMembersCard({ slug, members }: { slug: string; members: Member[] }) {
  const [disabling, setDisabling] = useState<Member | null>(null);
  const change = usePlatformChange(slug, (v: { member: Member; enabled: boolean }) =>
    systemApi.setMemberEnabled(slug, v.member.userId, v.enabled),
  (v) => `${v.member.email} ${v.enabled ? "enabled" : "disabled"}`);

  return (
    <Card>
      <CardHeader>
        <CardTitle className="text-base">Members</CardTitle>
        <CardDescription>An account is one login across every platform it belongs to.</CardDescription>
      </CardHeader>
      <CardContent className="p-0">
        <Table>
          <TableHeader>
            <TableRow><TableHead>Account</TableHead><TableHead>Role</TableHead><TableHead>Two-step</TableHead><TableHead>Status</TableHead><TableHead /></TableRow>
          </TableHeader>
          <TableBody>
            {members.map((m) => (
              <TableRow key={m.userId}>
                <TableCell>
                  <span className="block font-medium">{[m.firstName, m.lastName].filter(Boolean).join(" ") || m.email}</span>
                  <span className="block text-xs text-muted-foreground">{m.email}</span>
                </TableCell>
                <TableCell><RoleBadge role={m.role} /></TableCell>
                <TableCell className="text-xs">{TWO_STEP[m.twoStep]}</TableCell>
                <TableCell><EnabledBadge enabled={m.enabled} /></TableCell>
                <TableCell className="text-right">
                  {m.enabled ? (
                    <Button variant="outline" size="sm" onClick={() => setDisabling(m)}>Disable</Button>
                  ) : (
                    <Button variant="outline" size="sm" disabled={change.isPending}
                      onClick={() => change.mutate({ member: m, enabled: true })}>Enable</Button>
                  )}
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </CardContent>
      <ConfirmDialog
        open={disabling !== null}
        onOpenChange={(open) => !open && setDisabling(null)}
        title={`Disable ${disabling?.email ?? "this account"}?`}
        description="The account is signed out at once and cannot sign in to any platform until you enable it again."
        confirmLabel="Disable account"
        pending={change.isPending}
        onConfirm={() => disabling ? change.mutateAsync({ member: disabling, enabled: false }).then(() => setDisabling(null)) : undefined}
      />
    </Card>
  );
}
