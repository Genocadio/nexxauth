"use client";

import { Bell, Boxes, CreditCard, ShieldCheck } from "lucide-react";
import Link from "next/link";
import { FadeIn } from "@/components/shared/fade-in";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";

const SERVICES = [
  {
    id: "nexxauth",
    name: "Nexxauth",
    description: "Authentication, users, roles, sessions, keys, and security policies for your tenants.",
    icon: ShieldCheck,
    status: "Active",
    href: "/console/organisations",
    cta: "Manage tenants",
    color: "from-blue-500/10 to-indigo-500/10 text-blue-600 dark:text-blue-400",
  },
  {
    id: "nexxnotify",
    name: "Nexxnotify",
    description: "Notifications, OTP delivery, email/SMS templates, and event-driven messaging.",
    icon: Bell,
    status: "Coming soon",
    href: null,
    cta: null,
    color: "from-amber-500/10 to-orange-500/10 text-amber-600 dark:text-amber-400",
  },
  {
    id: "nexxpay",
    name: "Nexxpay",
    description: "Payments, billing, and transaction management for your tenants.",
    icon: CreditCard,
    status: "Coming soon",
    href: null,
    cta: null,
    color: "from-emerald-500/10 to-teal-500/10 text-emerald-600 dark:text-emerald-400",
  },
];

export default function ServicesPage() {
  return (
    <div className="space-y-6">
      <FadeIn>
        <div>
          <h1 className="text-2xl font-semibold tracking-tight">Services</h1>
          <p className="text-sm text-muted-foreground">
            Nexxserve services available to your platform. Open a tenant to manage service-specific configuration.
          </p>
        </div>
      </FadeIn>

      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-3">
        {SERVICES.map((service, i) => {
          const Icon = service.icon;
          return (
            <FadeIn key={service.id} delay={i * 0.05}>
              <Card className="h-full">
                <CardHeader className="pb-3">
                  <div className="flex items-start justify-between gap-3">
                    <div className={`flex h-11 w-11 items-center justify-center rounded-xl bg-gradient-to-br ${service.color}`}>
                      <Icon className="h-5 w-5" />
                    </div>
                    <Badge variant={service.status === "Active" ? "default" : "secondary"}>
                      {service.status}
                    </Badge>
                  </div>
                  <CardTitle className="mt-3 text-base">{service.name}</CardTitle>
                </CardHeader>
                <CardContent className="space-y-4">
                  <p className="text-sm text-muted-foreground">{service.description}</p>
                  {service.href ? (
                    <Button asChild variant="outline" size="sm">
                      <Link href={service.href}>{service.cta}</Link>
                    </Button>
                  ) : (
                    <p className="text-xs text-muted-foreground">Available in a future release.</p>
                  )}
                </CardContent>
              </Card>
            </FadeIn>
          );
        })}
      </div>

      <FadeIn delay={0.15}>
        <Card>
          <CardContent className="flex items-start gap-3 p-5">
            <div className="flex h-9 w-9 items-center justify-center rounded-lg bg-primary/10 text-primary">
              <Boxes className="h-4 w-4" />
            </div>
            <div>
              <p className="text-sm font-medium">Tenant-scoped services</p>
              <p className="mt-1 text-sm text-muted-foreground">
                Each tenant can use Nexxserve services independently. Sign in to Nexx, pick a tenant, then configure Nexxauth (and Nexxnotify when available) for that tenant.
              </p>
            </div>
          </CardContent>
        </Card>
      </FadeIn>
    </div>
  );
}
