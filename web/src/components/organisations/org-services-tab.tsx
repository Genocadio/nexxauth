"use client";

import { Bell, CreditCard, ShieldCheck } from "lucide-react";
import Link from "next/link";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";

export function OrgServicesTab({ organisationSlug }: { organisationSlug: string }) {
  const services = [
    {
      id: "nexxauth",
      name: "Nexxauth",
      description: "Authentication, users, roles, fields, clients, sessions, and signing keys for this tenant.",
      icon: ShieldCheck,
      status: "Active" as const,
      action: { label: "Open users", href: `/console/organisations/${organisationSlug}?tab=users` },
      secondary: { label: "Settings", href: `/console/organisations/${organisationSlug}?tab=settings` },
    },
    {
      id: "nexxnotify",
      name: "Nexxnotify",
      description: "Notifications and OTP/message delivery for this tenant. Configure templates, channels, and delivery policies.",
      icon: Bell,
      status: "Coming soon" as const,
      action: null,
      secondary: null,
    },
    {
      id: "nexxpay",
      name: "Nexxpay",
      description: "Payments and billing for this tenant. Manage payment flows, transactions, and billing settings.",
      icon: CreditCard,
      status: "Coming soon" as const,
      action: null,
      secondary: null,
    },
  ];

  return (
    <div className="space-y-4">
      <div>
        <h2 className="text-lg font-semibold">Services</h2>
        <p className="text-sm text-muted-foreground">
          Services available for this tenant. Nexxauth is active now; Nexxnotify and Nexxpay are coming soon.
        </p>
      </div>
      <div className="grid gap-4 md:grid-cols-2">
        {services.map((service) => {
          const Icon = service.icon;
          return (
            <Card key={service.id}>
              <CardHeader className="pb-3">
                <div className="flex items-start justify-between gap-3">
                  <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-primary/10 text-primary">
                    <Icon className="h-5 w-5" />
                  </div>
                  <Badge variant={service.status === "Active" ? "default" : "secondary"}>{service.status}</Badge>
                </div>
                <CardTitle className="text-base">{service.name}</CardTitle>
              </CardHeader>
              <CardContent className="space-y-4">
                <p className="text-sm text-muted-foreground">{service.description}</p>
                {service.action ? (
                  <div className="flex flex-wrap gap-2">
                    <Button asChild size="sm">
                      <Link href={service.action.href}>{service.action.label}</Link>
                    </Button>
                    {service.secondary ? (
                      <Button asChild size="sm" variant="outline">
                        <Link href={service.secondary.href}>{service.secondary.label}</Link>
                      </Button>
                    ) : null}
                  </div>
                ) : (
                  <p className="text-xs text-muted-foreground">This service is not available yet for this tenant.</p>
                )}
              </CardContent>
            </Card>
          );
        })}
      </div>
    </div>
  );
}
