"use client";

import Link from "next/link";
import { ChevronLeft } from "lucide-react";
import { toast } from "sonner";
import { FadeIn } from "@/components/shared/fade-in";
import { NexxpayModeBanner } from "@/components/payments/nexxpay-mode-banner";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Switch } from "@/components/ui/switch";
import { PAYMENT_METHOD_LABELS, type PlatformPaymentMethod } from "@/api/nexxpay";
import { usePlatformRole } from "@/hooks/queries";
import { useNexxpayConfig, useUpdatePlatformPaymentMethod } from "@/hooks/use-nexxpay";
import { getErrorMessage } from "@/types/errors";

export default function NexxpayPage() {
  const config = useNexxpayConfig();
  const canEdit = usePlatformRole() === "SUPER_USER";

  return (
    <div className="space-y-6">
      <FadeIn>
        <Button asChild variant="ghost" size="sm" className="-ml-2 mb-2">
          <Link href="/console/services"><ChevronLeft className="mr-1 h-4 w-4" />Services</Link>
        </Button>
        <h1 className="text-2xl font-semibold tracking-tight">Nexxpay</h1>
        <p className="text-sm text-muted-foreground">
          Choose which payment methods your organisations can use, and whether they may use their own provider accounts.
        </p>
      </FadeIn>

      {config.isLoading ? <p className="text-sm text-muted-foreground">Loading…</p> : null}
      {config.error ? <p className="text-sm text-destructive">{getErrorMessage(config.error)}</p> : null}

      {config.data ? (
        <>
          <NexxpayModeBanner enabled={config.data.enabled} sandbox={config.data.sandbox} currencies={config.data.currencies} />
          <div className="grid gap-4 md:grid-cols-2 xl:grid-cols-3">
            {config.data.methods.map((m) => (
              <MethodCard key={m.method} method={m} canEdit={canEdit} />
            ))}
          </div>
        </>
      ) : null}
    </div>
  );
}

function MethodCard({ method, canEdit }: { method: PlatformPaymentMethod; canEdit: boolean }) {
  const update = useUpdatePlatformPaymentMethod();
  const save = async (change: Partial<Pick<PlatformPaymentMethod, "enabled" | "allowByok">>) => {
    try {
      await update.mutateAsync({ method: method.method, enabled: method.enabled, allowByok: method.allowByok, ...change });
      toast.success(`${PAYMENT_METHOD_LABELS[method.method]} updated`);
    } catch (e) {
      toast.error(getErrorMessage(e));
    }
  };
  const disabled = !canEdit || update.isPending;

  return (
    <Card className={method.offered ? "" : "opacity-70"}>
      <CardHeader>
        <div className="flex items-center justify-between gap-2">
          <CardTitle className="text-base">{PAYMENT_METHOD_LABELS[method.method]}</CardTitle>
          <Badge variant={method.offered ? (method.enabled ? "default" : "secondary") : "outline"}>
            {method.offered ? (method.enabled ? "On" : "Off") : "Coming soon"}
          </Badge>
        </div>
        <CardDescription>
          {method.offered ? "Offered by Nexxpay." : "Not offered by Nexxpay yet."}
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-3">
        <label className="flex items-center justify-between gap-3 text-sm">
          Organisations can use it
          <Switch checked={method.enabled} disabled={disabled || !method.offered} onCheckedChange={(v) => save({ enabled: v })} />
        </label>
        <label className="flex items-center justify-between gap-3 text-sm">
          <span>
            Organisations may bring their own keys
            <span className="block text-xs text-muted-foreground">Payments then run through the organisation&apos;s own provider account.</span>
          </span>
          <Switch checked={method.allowByok} disabled={disabled} onCheckedChange={(v) => save({ allowByok: v })} />
        </label>
      </CardContent>
    </Card>
  );
}
