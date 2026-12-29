"use client";

import { useState } from "react";
import { toast } from "sonner";
import { PAYMENT_METHOD_LABELS } from "@/api/nexxpay";
import { systemApi, type SystemPaymentMethod } from "@/api/system";
import { PaymentCredentialsForm } from "@/components/payments/payment-credentials-form";
import { PageHeader } from "@/components/shared/page-header";
import { PaymentRatesForm } from "@/components/system/payment-rates-form";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Skeleton } from "@/components/ui/skeleton";
import { Switch } from "@/components/ui/switch";
import { useNexxpayChange, useSystemNexxpayConfig } from "@/hooks/use-system";
import { getErrorMessage } from "@/types/errors";

/**
 * NexxPay's own setup: which methods platforms may offer, and NexxPay's
 * provider keys for them (used by tenants on "NexxPay managed"). Each
 * provider says which keys it needs; nothing else is asked for.
 */
export default function SystemNexxpayPage() {
  const config = useSystemNexxpayConfig();

  return (
    <>
      <PageHeader
        title="NexxPay"
        description="Choose the payment methods platforms may offer, and set NexxPay's own provider keys for them. Tenants on their own keys set theirs in their organisation."
      />
      {config.isError ? <p className="text-sm text-destructive">{getErrorMessage(config.error)}</p> : null}
      {config.data ? (
        <div className="mb-4 flex flex-wrap gap-2 text-sm">
          <Badge variant={config.data.enabled ? "default" : "secondary"}>
            {config.data.enabled ? "NexxPay on" : "NexxPay off (NEXXPAY_ENABLED)"}
          </Badge>
          {config.data.sandbox ? <Badge variant="outline">Sandbox: payments are simulated, no provider is called</Badge> : null}
          <Badge variant="outline">Currencies: {config.data.currencies.join(", ")}</Badge>
        </div>
      ) : null}
      <div className="grid gap-4 lg:grid-cols-2">
        {config.data
          ? config.data.methods.map((m) => <MethodCard key={m.method} method={m} />)
          : [0, 1, 2].map((i) => <Skeleton key={i} className="h-48 w-full" />)}
      </div>
    </>
  );
}

function statusOf(m: SystemPaymentMethod): { label: string; variant: "default" | "secondary" | "outline" } {
  if (!m.provider && !m.live) return { label: "No provider yet", variant: "outline" };
  if (m.live && m.ready) return { label: "Live", variant: "default" };
  if (m.live) return { label: "Offered — keys missing", variant: "secondary" };
  return { label: "Not offered", variant: "secondary" };
}

function MethodCard({ method }: { method: SystemPaymentMethod }) {
  const label = PAYMENT_METHOD_LABELS[method.method];
  const [editing, setEditing] = useState(false);
  const status = statusOf(method);
  const hasKeys = method.keys.some((k) => k.set);

  const offer = useNexxpayChange((enabled: boolean) => systemApi.setPaymentMethodOffered(method.method, enabled),
    (enabled) => `${label} ${enabled ? "offered to platforms" : "no longer offered"}`);
  const save = useNexxpayChange((keys: Record<string, string>) => systemApi.setPaymentKeys(method.method, keys),
    () => `${label} keys saved`);
  const rates = useNexxpayChange((next: { provider: number; platforms: number }) =>
    systemApi.setPaymentRates(method.method, next.provider, next.platforms), () => `${label} rates saved`);
  const remove = useNexxpayChange(() => systemApi.removePaymentKeys(method.method), () => `${label} keys removed`);
  const [testing, setTesting] = useState(false);
  const busy = offer.isPending || save.isPending || remove.isPending || rates.isPending || testing;

  const test = async () => {
    setTesting(true);
    try {
      const result = await systemApi.testPaymentKeys(method.method);
      if (result.ok) toast.success(`${label}: the provider accepted these keys`);
      else toast.error(result.message ?? "The provider refused these keys");
    } catch (e) {
      toast.error(getErrorMessage(e));
    } finally {
      setTesting(false);
    }
  };

  return (
    <Card>
      <CardHeader>
        <div className="flex items-center justify-between gap-2">
          <CardTitle className="text-base">{label}</CardTitle>
          <Badge variant={status.variant}>{status.label}</Badge>
        </div>
        <CardDescription>
          {method.provider ? `Through ${method.provider.name}.` : "No provider is integrated for this method yet."}
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-4">
        <label className="flex items-center justify-between gap-3 text-sm">
          Offer {label} to platforms
          <Switch checked={method.offered} disabled={busy || (!method.offered && !method.provider && !method.live)}
            onCheckedChange={(v) => offer.mutate(v)} />
        </label>
        <PaymentRatesForm key={`${method.providerRateBps}-${method.defaultRateBps}`} method={method.method}
          providerRateBps={method.providerRateBps} defaultRateBps={method.defaultRateBps} pending={busy}
          onSave={(provider, platforms) => rates.mutate({ provider, platforms })} />
        {method.provider ? (
          editing ? (
            <PaymentCredentialsForm fields={method.provider.fields} saved={method.keys} hasSaved={hasKeys}
              pending={busy} onCancel={() => setEditing(false)}
              onSubmit={(keys) => save.mutate(keys, { onSuccess: () => setEditing(false) })} />
          ) : (
            <div className="space-y-2">
              <dl className="grid grid-cols-[auto_1fr] gap-x-3 gap-y-1 text-sm">
                {method.provider.fields.map((f) => {
                  const state = method.keys.find((k) => k.key === f.key);
                  return (
                    <div key={f.key} className="contents">
                      <dt className="text-muted-foreground">{f.label}</dt>
                      <dd className="truncate">
                        {state?.set ? (f.secret ? "Saved" : state.value) : <span className="text-muted-foreground">Not set</span>}
                      </dd>
                    </div>
                  );
                })}
              </dl>
              {method.keysUpdatedAt ? (
                <p className="text-xs text-muted-foreground">Keys saved {new Date(method.keysUpdatedAt).toLocaleString()}</p>
              ) : null}
              <div className="flex flex-wrap gap-2">
                <Button size="sm" variant="outline" disabled={busy} onClick={() => setEditing(true)}>
                  {hasKeys ? "Change keys" : "Set keys"}
                </Button>
                {hasKeys ? (
                  <>
                    <Button size="sm" variant="outline" disabled={busy} onClick={test}>Test</Button>
                    <Button size="sm" variant="ghost" disabled={busy} onClick={() => remove.mutate(undefined)}>Remove keys</Button>
                  </>
                ) : null}
              </div>
            </div>
          )
        ) : null}
      </CardContent>
    </Card>
  );
}
