"use client";

import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { formatRate, percentToBps } from "@/lib/money";

/**
 * A method's rates, typed as percentages: what the provider charges NexxPay,
 * and what platforms pay unless they have their own rate.
 */
export function PaymentRatesForm({ method, providerRateBps, defaultRateBps, pending, onSave }: {
  method: string;
  providerRateBps: number;
  defaultRateBps: number;
  pending: boolean;
  onSave: (providerRateBps: number, defaultRateBps: number) => void;
}) {
  const [provider, setProvider] = useState(String(providerRateBps / 100));
  const [platforms, setPlatforms] = useState(String(defaultRateBps / 100));
  const providerBps = percentToBps(provider);
  const platformBps = percentToBps(platforms);
  const changed = providerBps !== providerRateBps || platformBps !== defaultRateBps;
  const margin = providerBps !== null && platformBps !== null ? platformBps - providerBps : null;

  return (
    <form className="space-y-2" onSubmit={(e) => {
      e.preventDefault();
      if (providerBps !== null && platformBps !== null) onSave(providerBps, platformBps);
    }}>
      <div className="grid grid-cols-2 gap-3">
        <div className="space-y-1">
          <Label htmlFor={`${method}-provider-rate`}>Provider rate (%)</Label>
          <Input id={`${method}-provider-rate`} inputMode="decimal" value={provider} aria-invalid={providerBps === null || undefined}
            onChange={(e) => setProvider(e.target.value)} />
        </div>
        <div className="space-y-1">
          <Label htmlFor={`${method}-default-rate`}>Platforms pay (%)</Label>
          <Input id={`${method}-default-rate`} inputMode="decimal" value={platforms} aria-invalid={platformBps === null || undefined}
            onChange={(e) => setPlatforms(e.target.value)} />
        </div>
      </div>
      <div className="flex items-center justify-between gap-2 text-xs text-muted-foreground">
        <span>
          {margin === null ? "Rates are percentages, e.g. 2.5" : `NexxPay keeps ${formatRate(margin)} by default. Each platform can get its own rate on its page.`}
        </span>
        <Button type="submit" size="sm" variant="outline" disabled={pending || !changed || margin === null}>Save rates</Button>
      </div>
    </form>
  );
}
