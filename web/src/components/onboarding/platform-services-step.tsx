"use client";

import { Bell, CreditCard, ShieldCheck, type LucideIcon } from "lucide-react";
import { useState } from "react";
import { toast } from "sonner";
import { servicesApi } from "@/api/services";
import { PAYMENT_METHOD_LABELS } from "@/api/nexxpay";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Switch } from "@/components/ui/switch";
import { useNexxnotifyConfig, useNexxnotifyStatus, usePlatformSlug } from "@/hooks/queries";
import { useNexxpayConfig, useUpdatePlatformPaymentMethod } from "@/hooks/use-nexxpay";
import { getErrorMessage } from "@/types/errors";

const NOTIFY_CHANNELS = [
  { id: "email", label: "Email" },
  { id: "sms", label: "SMS" },
  { id: "whatsapp", label: "WhatsApp" },
  { id: "push", label: "Push" },
] as const;

/**
 * Owner setup, step 3: which services this platform offers its organisations.
 * Everything here stays editable under Platform services.
 */
export function PlatformServicesStep({ onContinue }: { onContinue: () => void }) {
  return (
    <div className="space-y-4">
      <ServiceRow
        icon={ShieldCheck}
        name="NexxAuth"
        status="Included"
        description="Sign-in, users, roles and sessions. Every organisation has it; you configure it per organisation next."
      />
      <NotifyRow />
      <PayRow />
      <p className="text-xs text-muted-foreground">
        You can change all of this later under <strong>Platform services</strong>.
      </p>
      <div className="flex justify-end">
        <Button onClick={onContinue}>Continue to your first organisation</Button>
      </div>
    </div>
  );
}

function ServiceRow({
  icon: Icon,
  name,
  status,
  description,
  children,
}: {
  icon: LucideIcon;
  name: string;
  status: string;
  description: string;
  children?: React.ReactNode;
}) {
  return (
    <Card>
      <CardHeader className="pb-3">
        <div className="flex items-center justify-between gap-3">
          <CardTitle className="flex items-center gap-2 text-base">
            <Icon className="h-4 w-4" aria-hidden="true" /> {name}
          </CardTitle>
          <Badge variant={status === "Unavailable" || status === "Not enabled" ? "secondary" : "default"}>{status}</Badge>
        </div>
        <CardDescription>{description}</CardDescription>
      </CardHeader>
      {children ? <CardContent className="space-y-2">{children}</CardContent> : null}
    </Card>
  );
}

function NotifyRow() {
  const platformSlug = usePlatformSlug();
  const status = useNexxnotifyStatus();
  const available = status.data?.available === true;
  const config = useNexxnotifyConfig({ scope: "global" });
  const [saving, setSaving] = useState<string | null>(null);

  if (!available) {
    return (
      <ServiceRow
        icon={Bell}
        name="NexxNotify"
        status={status.isLoading ? "Checking" : "Unavailable"}
        description="Email, SMS, WhatsApp and push for verification codes and links. This server is not connected to NexxNotify yet (NEXXNOTIFY_URL), so you can skip it."
      />
    );
  }

  const toggle = async (channel: string, enabled: boolean) => {
    if (!platformSlug) return;
    setSaving(channel);
    try {
      await servicesApi.putNexxnotifyChannel(platformSlug, channel, { scope: "global", enabled });
      await config.refetch();
    } catch (e) {
      toast.error(getErrorMessage(e));
    } finally {
      setSaving(null);
    }
  };

  return (
    <ServiceRow
      icon={Bell}
      name="NexxNotify"
      status="Available"
      description="Choose the channels organisations may send through. Add each channel's provider afterwards under Platform services › NexxNotify."
    >
      {NOTIFY_CHANNELS.map(({ id, label }) => {
        const enabled = config.data?.channels.find((c) => c.channel === id)?.enabled ?? false;
        return (
          <label key={id} className="flex items-center justify-between gap-3 text-sm">
            {label}
            <Switch checked={enabled} disabled={!config.data || saving === id} onCheckedChange={(v) => void toggle(id, v)} />
          </label>
        );
      })}
    </ServiceRow>
  );
}

function PayRow() {
  const config = useNexxpayConfig();
  const update = useUpdatePlatformPaymentMethod();

  if (!config.data?.enabled) {
    return (
      <ServiceRow
        icon={CreditCard}
        name="NexxPay"
        status={config.isLoading ? "Checking" : "Not enabled"}
        description="Mobile money and card payments. NexxPay is not switched on for this server (NEXXPAY_ENABLED), so you can skip it."
      />
    );
  }

  const offered = config.data.methods.filter((m) => m.offered);
  return (
    <ServiceRow
      icon={CreditCard}
      name="NexxPay"
      status={config.data.sandbox ? "Sandbox" : "Available"}
      description="Choose the payment methods organisations may use. Each organisation then turns on the ones it wants."
    >
      {offered.map((m) => (
        <label key={m.method} className="flex items-center justify-between gap-3 text-sm">
          {PAYMENT_METHOD_LABELS[m.method]}
          <Switch
            checked={m.enabled}
            disabled={update.isPending}
            onCheckedChange={(enabled) =>
              update.mutate(
                { method: m.method, enabled, allowByok: m.allowByok },
                { onError: (e) => toast.error(getErrorMessage(e)) },
              )
            }
          />
        </label>
      ))}
    </ServiceRow>
  );
}
