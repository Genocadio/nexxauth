"use client";

import { useState } from "react";
import { KeyRound } from "lucide-react";
import { systemApi, type SystemPlatformDetail } from "@/api/system";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Switch } from "@/components/ui/switch";
import { usePlatformChange } from "@/hooks/use-system";

type Organisation = SystemPlatformDetail["organisations"][number];
type Client = Organisation["clients"][number];

/** Each organisation's clients (switchable) and its signing key (rotatable). */
export function PlatformOrganisationsCard({ slug, organisations }: { slug: string; organisations: Organisation[] }) {
  const [rotating, setRotating] = useState<Organisation | null>(null);
  const client = usePlatformChange(slug, (v: { org: Organisation; client: Client; enabled: boolean }) =>
    systemApi.setClientEnabled(slug, v.org.id, v.client.id, v.enabled),
  (v) => `${v.client.name} ${v.enabled ? "enabled" : "disabled"}`);
  const rotate = usePlatformChange(slug, (org: Organisation) => systemApi.rotateKey(slug, org.id),
    (org) => `New signing key for ${org.name}`);

  return (
    <Card>
      <CardHeader>
        <CardTitle className="text-base">Organisations</CardTitle>
        <CardDescription>A disabled client is refused at once. Rotating a key signs new tokens with a fresh key; tokens already issued keep working until they expire.</CardDescription>
      </CardHeader>
      <CardContent className="space-y-3">
        {organisations.length === 0 ? <p className="text-sm text-muted-foreground">No organisations yet.</p> : null}
        {organisations.map((org) => (
          <div key={org.id} className="space-y-2 rounded-lg border p-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div>
                <p className="text-sm font-medium">{org.name}</p>
                <p className="text-xs text-muted-foreground"><span className="font-mono">{org.slug}</span> · {org.users} users</p>
              </div>
              <Button variant="outline" size="sm" onClick={() => setRotating(org)}>
                <KeyRound className="h-4 w-4" aria-hidden="true" /> Rotate signing key
              </Button>
            </div>
            {org.clients.map((c) => (
              <label key={c.id} className="flex items-center justify-between gap-3 text-sm">
                <span className="flex items-center gap-2">{c.name}<Badge variant="outline">{c.type}</Badge></span>
                <Switch checked={c.enabled} disabled={client.isPending} aria-label={`${c.name} enabled`}
                  onCheckedChange={(enabled) => client.mutate({ org, client: c, enabled })} />
              </label>
            ))}
            {org.clients.length === 0 ? <p className="text-xs text-muted-foreground">No clients.</p> : null}
          </div>
        ))}
      </CardContent>
      <ConfirmDialog
        open={rotating !== null}
        onOpenChange={(open) => !open && setRotating(null)}
        title={`Rotate ${rotating?.name ?? ""}'s signing key?`}
        description="Apps that cache the public keys pick up the new key from the keys endpoint. Use the platform console to revoke a key if it was leaked."
        confirmLabel="Rotate key"
        pending={rotate.isPending}
        onConfirm={() => rotating ? rotate.mutateAsync(rotating).then(() => setRotating(null)) : undefined}
      />
    </Card>
  );
}
