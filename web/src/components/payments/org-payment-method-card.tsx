"use client";

import { useState } from "react";
import { toast } from "sonner";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Switch } from "@/components/ui/switch";
import { PAYMENT_METHOD_LABELS, type OrgPaymentMethod, type PaymentMode } from "@/api/nexxpay";
import { PaymentCredentialsForm } from "@/components/payments/payment-credentials-form";
import { useOrgPaymentMutations } from "@/hooks/use-nexxpay";
import { getErrorMessage } from "@/types/errors";

function statusOf(m: OrgPaymentMethod): { label: string; variant: "default" | "secondary" | "outline" } {
  if (!m.available) return { label: "Not available", variant: "outline" };
  if (m.ready) return { label: "Ready", variant: "default" };
  if (m.enabled && m.mode === "BYOK") return { label: "Needs credentials", variant: "secondary" };
  return { label: "Off", variant: "secondary" };
}

export function OrgPaymentMethodCard({ organisationId, method, canEdit }: {
  organisationId: number;
  method: OrgPaymentMethod;
  canEdit: boolean;
}) {
  const { updateMethod, setCredentials, removeCredentials, testCredentials } = useOrgPaymentMutations(organisationId);
  const [editingCredentials, setEditingCredentials] = useState(false);
  const label = PAYMENT_METHOD_LABELS[method.method];
  const status = statusOf(method);
  const busy = updateMethod.isPending || setCredentials.isPending || removeCredentials.isPending
    || testCredentials.isPending;

  const run = async (action: () => Promise<unknown>, done: string) => {
    try {
      await action();
      toast.success(done);
      return true;
    } catch (e) {
      toast.error(getErrorMessage(e));
      return false;
    }
  };
  const save = (change: Partial<Pick<OrgPaymentMethod, "enabled" | "mode">>) =>
    run(() => updateMethod.mutateAsync({ method: method.method, enabled: method.enabled, mode: method.mode, ...change }),
      `${label} updated`);

  return (
    <Card className={method.available ? "" : "opacity-70"}>
      <CardHeader>
        <div className="flex items-center justify-between gap-2">
          <CardTitle className="text-base">{label}</CardTitle>
          <Badge variant={status.variant}>{status.label}</Badge>
        </div>
        <CardDescription>
          {method.available ? "Enabled for this platform." : "Turn it on for the platform in Services → Nexxpay first."}
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-3">
        <label className="flex items-center justify-between gap-3 text-sm">
          Accept {label}
          <Switch checked={method.enabled} disabled={!canEdit || busy || (!method.available && !method.enabled)}
            onCheckedChange={(v) => save({ enabled: v })} />
        </label>
        <div className="flex items-center justify-between gap-3 text-sm">
          <span>Provider account</span>
          <Select value={method.mode} disabled={!canEdit || busy}
            onValueChange={(v) => save({ mode: v as PaymentMode })}>
            <SelectTrigger className="w-44" aria-label={`${label} provider account`}><SelectValue /></SelectTrigger>
            <SelectContent>
              <SelectItem value="MANAGED">Nexxpay managed</SelectItem>
              <SelectItem value="BYOK" disabled={!method.byokAllowed}>Own keys (BYOK)</SelectItem>
            </SelectContent>
          </Select>
        </div>
        {method.mode === "BYOK" || method.credentialsSet ? (
          <CredentialsSection method={method} canEdit={canEdit} busy={busy} editing={editingCredentials}
            onEdit={setEditingCredentials}
            onSave={async (credentials) => {
              if (await run(() => setCredentials.mutateAsync({ method: method.method, credentials }), "Credentials saved")) {
                setEditingCredentials(false);
              }
            }}
            onRemove={() => run(() => removeCredentials.mutateAsync(method.method), "Credentials removed")}
            onTest={async () => {
              try {
                const result = await testCredentials.mutateAsync(method.method);
                if (result.ok) toast.success(`${label}: the provider accepted these keys`);
                else toast.error(result.message ?? "The provider refused these keys");
              } catch (e) {
                toast.error(getErrorMessage(e));
              }
            }} />
        ) : null}
      </CardContent>
    </Card>
  );
}

function CredentialsSection({ method, canEdit, busy, editing, onEdit, onSave, onRemove, onTest }: {
  method: OrgPaymentMethod;
  canEdit: boolean;
  busy: boolean;
  editing: boolean;
  onEdit: (editing: boolean) => void;
  onSave: (credentials: Record<string, string>) => void;
  onRemove: () => void;
  onTest: () => void;
}) {
  if (!method.provider) {
    return <p className="text-sm text-muted-foreground">Own keys are not available for this method yet: no provider is integrated.</p>;
  }
  if (editing) {
    return (
      <div className="space-y-1">
        <p className="text-sm font-medium">{method.provider.name} keys</p>
        <PaymentCredentialsForm fields={method.provider.fields} hasSaved={method.credentialsSet} pending={busy}
          onSubmit={onSave} onCancel={() => onEdit(false)} />
      </div>
    );
  }
  return (
    <div className="flex flex-wrap items-center gap-2 text-sm">
      <span className="text-muted-foreground">
        {method.credentialsSet
          ? `Credentials set${method.credentialsUpdatedAt ? ` ${new Date(method.credentialsUpdatedAt).toLocaleDateString()}` : ""}`
          : "No credentials yet"}
      </span>
      {canEdit ? (
        <div className="ml-auto flex gap-2">
          <Button size="sm" variant="outline" disabled={busy || !method.byokAllowed} onClick={() => onEdit(true)}>
            {method.credentialsSet ? "Change keys" : `Add ${method.provider.name} keys`}
          </Button>
          {method.credentialsSet ? (
            <>
              <Button size="sm" variant="outline" disabled={busy} onClick={onTest}>Test</Button>
              <Button size="sm" variant="ghost" disabled={busy} onClick={onRemove}>Remove</Button>
            </>
          ) : null}
        </div>
      ) : null}
    </div>
  );
}
