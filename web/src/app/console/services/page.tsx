"use client";

import { Bell, CreditCard, ShieldCheck } from "lucide-react";
import Link from "next/link";
import { FadeIn } from "@/components/shared/fade-in";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { useNexxnotifyStatus } from "@/hooks/queries";
import { useNexxpayStatus } from "@/hooks/use-nexxpay";

export default function ServicesPage() {
  const nexxnotify = useNexxnotifyStatus();
  const nexxnotifyAvailable = nexxnotify.data?.available === true;
  const nexxnotifyConfigured = nexxnotify.data?.configured === true;
  const nexxnotifyChecking = nexxnotify.isLoading;
  const nexxpayStatus = useNexxpayStatus();

  const SERVICES = [
    {
      id: "nexxauth",
      name: "NexxAuth",
      description: "Users, roles, sessions, keys and sign-in policies. It has no platform-wide settings: each organisation configures its own.",
      icon: ShieldCheck,
      status: "Active" as const,
      href: null as string | null,
      cta: null as string | null,
      color: "text-foreground",
      disabled: false,
      note: "Configured in each organisation, under its NexxAuth tab." as string | null,
    },
    {
      id: "nexxnotify",
      name: "NexxNotify",
      description: "The channels and providers every organisation sends through: email, SMS, WhatsApp and push.",
      icon: Bell,
      status: nexxnotifyChecking ? "Checking" : nexxnotifyAvailable ? "Active" : "Unavailable",
      href: nexxnotifyAvailable ? "/console/services/nexxnotify" : null,
      cta: nexxnotifyAvailable ? "Configure channels" : null,
      color: "text-foreground",
      disabled: !nexxnotifyAvailable,
      note: nexxnotifyChecking
        ? "Checking Nexxnotify service..."
        : nexxnotifyAvailable
          ? null
          : nexxnotifyConfigured
            ? "Nexxnotify service is configured but not reachable. Features are disabled."
            : "Nexxnotify is not configured in backend env (NEXXNOTIFY_URL). Features are disabled.",
    },
    {
      id: "nexxpay",
      name: "NexxPay",
      description: "Which payment methods organisations may use, and whether they may bring their own provider keys.",
      icon: CreditCard,
      status: nexxpayStatus,
      href: "/console/services/nexxpay",
      cta: "Configure methods",
      color: "text-foreground",
      disabled: false,
      note: null,
    },
  ];

  return (
    <div className="space-y-6">
      <FadeIn>
        <div>
          <h1 className="text-2xl font-semibold tracking-tight">Platform services</h1>
          <p className="text-sm text-muted-foreground">
            Settings that apply to every organisation on this platform. An organisation&apos;s own users, deliveries,
            templates and payments are managed inside that organisation.
          </p>
        </div>
      </FadeIn>

      <FadeIn delay={0.05}>
        <div className="grid gap-4 md:grid-cols-3">
          {SERVICES.map((service) => {
            const Icon = service.icon;
            return (
              <Card key={service.id} className={!service.disabled ? "" : "opacity-80"}>
                <CardHeader className="space-y-3">
                  <div className="flex items-start justify-between gap-3">
                    <div className={`flex h-10 w-10 items-center justify-center rounded-lg border bg-muted ${service.color}`}>
                      <Icon className="h-5 w-5" />
                    </div>
                    <Badge variant={service.status === "Active" ? "default" : service.status === "Unavailable" ? "destructive" : "secondary"}>{service.status}</Badge>
                  </div>
                  <div>
                    <CardTitle className="text-base">{service.name}</CardTitle>
                    <p className="mt-1 text-sm text-muted-foreground">{service.description}</p>
                  </div>
                </CardHeader>
                <CardContent className="space-y-2">
                  {!service.disabled && service.href ? (
                    <Button asChild size="sm">
                      <Link href={service.href}>{service.cta}</Link>
                    </Button>
                  ) : (
                    <p className="text-xs text-muted-foreground">{service.note}</p>
                  )}
                </CardContent>
              </Card>
            );
          })}
        </div>
      </FadeIn>

    </div>
  );
}
