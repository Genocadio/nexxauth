"use client";

import { Bell, Boxes, CreditCard, ShieldCheck } from "lucide-react";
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
      name: "Nexxauth",
      description: "Authentication, users, roles, sessions, keys, and security policies for your tenants.",
      icon: ShieldCheck,
      status: "Active" as const,
      href: "/console/organisations",
      cta: "Manage tenants",
      color: "from-blue-500/10 to-indigo-500/10 text-blue-600 dark:text-blue-400",
      disabled: false,
      note: null as string | null,
    },
    {
      id: "nexxnotify",
      name: "Nexxnotify",
      description: "Notifications, OTP delivery, email/SMS/WhatsApp/push messaging, and channel configuration.",
      icon: Bell,
      status: nexxnotifyChecking ? "Checking" : nexxnotifyAvailable ? "Active" : "Unavailable",
      href: nexxnotifyAvailable ? "/console/services/nexxnotify" : null,
      cta: nexxnotifyAvailable ? "Manage Nexxnotify" : null,
      color: "from-amber-500/10 to-orange-500/10 text-amber-600 dark:text-amber-400",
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
      name: "Nexxpay",
      description: "Mobile money (MTN MoMo, Airtel Money) and card payments for your tenants, managed or with their own keys.",
      icon: CreditCard,
      status: nexxpayStatus,
      href: "/console/services/nexxpay",
      cta: "Manage Nexxpay",
      color: "from-emerald-500/10 to-teal-500/10 text-emerald-600 dark:text-emerald-400",
      disabled: false,
      note: null,
    },
  ];

  return (
    <div className="space-y-6">
      <FadeIn>
        <div>
          <h1 className="text-2xl font-semibold tracking-tight">Services</h1>
          <p className="text-sm text-muted-foreground">
            Nexxserve products available to your tenants. Configure global service settings and open a tenant to manage service access.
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
                    <div className={`flex h-10 w-10 items-center justify-center rounded-xl bg-gradient-to-br ${service.color}`}>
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

      <FadeIn delay={0.1}>
        <Card>
          <CardContent className="flex items-start gap-3 p-5">
            <div className="flex h-9 w-9 items-center justify-center rounded-lg bg-primary/10 text-primary">
              <Boxes className="h-4 w-4" />
            </div>
            <div className="space-y-1">
              <p className="text-sm font-medium">Tenant-level access</p>
              <p className="text-sm text-muted-foreground">
                Each tenant can use the services enabled for your Nexxserve workspace. Open a tenant to manage its Nexxauth setup now; Nexxnotify global channels/providers can be configured here, and Nexxpay will appear when enabled.
              </p>
            </div>
          </CardContent>
        </Card>
      </FadeIn>
    </div>
  );
}
