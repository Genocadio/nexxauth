"use client";

import { useState } from "react";
import { KeyRound, RefreshCw, ShieldOff } from "lucide-react";
import { CopyButton } from "@/components/shared/copy-button";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { ErrorState } from "@/components/shared/error-state";
import { TableSkeleton } from "@/components/shared/loading";
import { ToneBadge } from "@/components/shared/status-badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { useRevokeOrgKey, useRotateOrgKey } from "@/hooks/mutations";
import { useOrgKeys, usePlatformRole } from "@/hooks/queries";
import type { OrganisationKeyResponse } from "@/types/api";

interface OrgKeysTabProps {
  platformSlug: string;
  organisationId: number;
}

export function OrgKeysTab({ platformSlug, organisationId }: OrgKeysTabProps) {
  const keys = useOrgKeys(organisationId);
  const rotate = useRotateOrgKey(platformSlug, organisationId);
  const revoke = useRevokeOrgKey(platformSlug, organisationId);
  const canEdit = usePlatformRole() === "SUPER_USER";
  const [rotateOpen, setRotateOpen] = useState(false);
  const [revoking, setRevoking] = useState<OrganisationKeyResponse | null>(null);

  // The active key first, then retired keys that still verify older tokens.
  const sorted = [...(keys.data ?? [])].sort((a, b) => Number(b.active) - Number(a.active));

  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex items-center gap-2 text-base">
          <KeyRound className="size-4" /> Signing keys
        </CardTitle>
        <CardDescription>
          This organisation&apos;s tokens are signed with its own RSA keypair; the private key never leaves the server.
          Retired keys stay listed, and keep verifying, until the tokens they signed expire.
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-4">
        {keys.isLoading ? (
          <TableSkeleton rows={3} columns={2} />
        ) : keys.isError ? (
          <ErrorState error={keys.error} onRetry={() => keys.refetch()} />
        ) : sorted.length === 0 ? (
          <p className="text-sm text-muted-foreground">No signing key yet — one is created on the first sign-in.</p>
        ) : (
          sorted.map((key) => (
            <KeyRow key={key.kid} signingKey={key} canRevoke={canEdit} onRevoke={() => setRevoking(key)} />
          ))
        )}
        {canEdit ? (
          <div className="flex flex-col gap-2 rounded-lg border border-dashed p-4 sm:flex-row sm:items-center sm:justify-between">
            <div>
              <p className="text-sm font-medium">Rotate the active key</p>
              <p className="text-xs text-muted-foreground">
                Routine: a fresh key signs from now on; tokens signed with the old one keep working until they expire.
              </p>
            </div>
            <Button variant="outline" size="sm" disabled={rotate.isPending} onClick={() => setRotateOpen(true)}>
              <RefreshCw className={rotate.isPending ? "animate-spin" : ""} />
              Rotate key
            </Button>
          </div>
        ) : null}
      </CardContent>

      <ConfirmDialog
        open={rotateOpen}
        onOpenChange={setRotateOpen}
        title="Rotate signing key?"
        description="A new keypair is generated and becomes active immediately. Existing access tokens keep working until they expire."
        confirmLabel="Rotate key"
        pending={rotate.isPending}
        onConfirm={async () => {
          await rotate.mutateAsync();
          setRotateOpen(false);
        }}
      />
      <ConfirmDialog
        open={revoking !== null}
        onOpenChange={(open) => !open && setRevoking(null)}
        title="Revoke this key?"
        description={
          revoking?.active
            ? "For a leaked key. Every token it signed stops working now, so all signed-in users of this organisation must sign in again. A fresh key takes over."
            : "For a leaked key. Tokens it signed that have not expired yet stop working now."
        }
        confirmLabel="Revoke key"
        pending={revoke.isPending}
        onConfirm={async () => {
          if (revoking) await revoke.mutateAsync(revoking.kid);
          setRevoking(null);
        }}
      />
    </Card>
  );
}

function KeyRow({
  signingKey,
  canRevoke,
  onRevoke,
}: {
  signingKey: OrganisationKeyResponse;
  canRevoke: boolean;
  onRevoke: () => void;
}) {
  return (
    <div className="rounded-lg border p-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex min-w-0 items-center gap-2">
          <ToneBadge tone={signingKey.active ? "success" : "secondary"}>
            {signingKey.active ? "Active" : "Retired"}
          </ToneBadge>
          <span className="truncate font-mono text-xs text-muted-foreground" title="Key id (kid)">
            {signingKey.kid}
          </span>
        </div>
        {canRevoke ? (
          <Button variant="ghost" size="sm" className="text-destructive" onClick={onRevoke}>
            <ShieldOff /> Revoke
          </Button>
        ) : null}
      </div>
      {signingKey.active ? (
        <div className="relative mt-3">
          <pre className="max-h-40 overflow-auto rounded-md bg-muted p-3 pr-12 font-mono text-[10px] leading-relaxed text-muted-foreground">
            {signingKey.publicKey}
          </pre>
          <CopyButton value={signingKey.publicKey} label="Copy public key" className="absolute right-3 top-3" />
        </div>
      ) : null}
    </div>
  );
}
