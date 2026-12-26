"use client";

import { Bell, CreditCard, ShieldCheck, type LucideIcon } from "lucide-react";
import { toast } from "sonner";
import { PAYMENT_METHOD_LABELS } from "@/api/nexxpay";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Switch } from "@/components/ui/switch";
import { useNexxnotifyStatus } from "@/hooks/queries";
import { NotifyChannelSwitches } from "@/components/services/notify-channel-switches";
import { useNexxpayConfig, useUpdatePlatformPaymentMethod } from "@/hooks/use-nexxpay";
import { getErrorMessage } from "@/types/errors";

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
  const status = useNexxnotifyStatus();

  if (status.data?.available !== true) {
    return (
      <ServiceRow
        icon={Bell}
        name="NexxNotify"
        status={status.isLoading ? "Checking" : "Unavailable"}
        description="Email, SMS, WhatsApp and push for verification codes and links. This server is not connected to NexxNotify yet, so you can skip it."
      />
    );
  }

  return (
    <ServiceRow
      icon={Bell}
      name="NexxNotify"
      status="Available"
      description="Choose the channels your organisations may send through. The email and SMS providers are set up by the system owner."
    >
      <NotifyChannelSwitches compact />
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
