"use client";

import { useState } from "react";
import { PAYMENT_METHOD_LABELS } from "@/api/nexxpay";
import { systemApi, type PlatformPaymentRate } from "@/api/system";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { useNexxpayChange, usePlatformPaymentRates } from "@/hooks/use-system";
import { formatRate, percentToBps } from "@/lib/money";
import { getErrorMessage } from "@/types/errors";

/** What a platform pays NexxPay per payment, per method. Only the system owner changes it. */
export function PlatformPaymentRatesCard({ slug }: { slug: string }) {
  const rates = usePlatformPaymentRates(slug);
  return (
    <Card>
      <CardHeader>
        <CardTitle className="text-base">NexxPay rates</CardTitle>
        <CardDescription>
          What this platform pays per payment into NexxPay&apos;s account. The platform sees its rate but cannot change it.
        </CardDescription>
      </CardHeader>
      <CardContent className="space-y-4">
        {rates.isError ? <p className="text-sm text-destructive">{getErrorMessage(rates.error)}</p> : null}
        {(rates.data ?? []).map((rate) => <RateRow key={rate.method} slug={slug} rate={rate} />)}
      </CardContent>
    </Card>
  );
}

function RateRow({ slug, rate }: { slug: string; rate: PlatformPaymentRate }) {
  const label = PAYMENT_METHOD_LABELS[rate.method];
  const [value, setValue] = useState(rate.customRateBps == null ? "" : String(rate.customRateBps / 100));
  const bps = value.trim() === "" ? null : percentToBps(value);
  const invalid = value.trim() !== "" && bps === null;
  const save = useNexxpayChange((next: number | null) => systemApi.setPlatformPaymentRate(slug, rate.method, next),
    (next) => (next === null ? `${label} back on the default rate` : `${label} rate set to ${formatRate(next)}`));

  return (
    <div className="space-y-1">
      <div className="flex flex-wrap items-center justify-between gap-2 text-sm">
        <span className="font-medium">{label}</span>
        <span className="flex items-center gap-2">
          <Badge variant={rate.customRateBps == null ? "secondary" : "default"}>
            Pays {formatRate(rate.rateBps)}{rate.customRateBps == null ? " (default)" : ""}
          </Badge>
          <Badge variant={rate.marginBps < 0 ? "destructive" : "outline"}>
            NexxPay keeps {formatRate(rate.marginBps)}
          </Badge>
        </span>
      </div>
      <form className="flex items-center gap-2" onSubmit={(e) => {
        e.preventDefault();
        if (!invalid) save.mutate(bps);
      }}>
        <Input aria-label={`${label} rate for this platform (%)`} inputMode="decimal" className="w-32"
          placeholder={`${rate.defaultRateBps / 100} (default)`} value={value} aria-invalid={invalid || undefined}
          onChange={(e) => setValue(e.target.value)} />
        <span className="text-xs text-muted-foreground">%  · provider {formatRate(rate.providerRateBps)}</span>
        <Button type="submit" size="sm" variant="outline" className="ml-auto" disabled={save.isPending || invalid}>
          {value.trim() === "" ? "Use default" : "Save"}
        </Button>
      </form>
    </div>
  );
}
