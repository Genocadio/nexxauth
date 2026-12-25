"use client";

import { Bell, CreditCard, ShieldCheck } from "lucide-react";
import Link from "next/link";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { useNexxnotifyStatus } from "@/hooks/queries";
import { useNexxpayStatus } from "@/hooks/use-nexxpay";

export function OrgServicesTab({ organisationSlug }: { organisationSlug: string }) {
  const nexxnotify = useNexxnotifyStatus();
  const notifyAvailable = nexxnotify.data?.available === true;
  const notifyChecking = nexxnotify.isLoading;
  const nexxpayStatus = useNexxpayStatus();

  const services = [
    {
      id: "nexxauth",
      name: "Nexxauth",
      description: "Authentication, users, roles, fields, clients, sessions, and signing keys for this organisation.",
      icon: ShieldCheck,
      status: "Active" as const,
      action: { label: "Open users", href: `/console/organisations/${organisationSlug}?tab=users` },
      secondary: { label: "Settings", href: `/console/organisations/${organisationSlug}?tab=settings` },
      note: null as string | null,
    },
    {
      id: "nexxnotify",
      name: "Nexxnotify",
      description: "Notifications and message delivery for this organisation. Channel-level config is managed globally; organisation templates live in Nexxauth settings when the service is available.",
      icon: Bell,
      status: (notifyChecking ? "Checking" : notifyAvailable ? "Active" : "Unavailable") as "Active" | "Unavailable" | "Checking",
      action: notifyAvailable ? { label: "Global channels", href: "/console/services/nexxnotify" } : null,
      secondary: notifyAvailable ? { label: "Organisation templates", href: `/console/organisations/${organisationSlug}?tab=settings` } : null,
      note: notifyChecking ? "Checking service status..." : notifyAvailable ? null : "Service unavailable. Configure NEXXNOTIFY_URL in backend env and ensure Nexxnotify is running.",
    },
    {
      id: "nexxpay",
      name: "Nexxpay",
      description: "Mobile money and card payments for this organisation, through Nexxpay or its own provider keys.",
      icon: CreditCard,
      status: nexxpayStatus,
      action: { label: "Payments", href: `/console/organisations/${organisationSlug}?tab=payments` },
      secondary: { label: "Platform methods", href: "/console/services/nexxpay" },
      note: null as string | null,
    },
  ];

  return (
    <div className="space-y-4">
      <div>
        <h2 className="text-base font-medium">Services</h2>
        <p className="text-sm text-muted-foreground">Services available to this organisation in Nexxserve.</p>
      </div>
      <div className="grid gap-4 md:grid-cols-2 xl:grid-cols-3">
        {services.map((service) => {
          const Icon = service.icon;
          const active = service.status === "Active" || service.status === "Sandbox";
          return (
            <Card key={service.id} className={active ? "" : "opacity-80"}>
              <CardHeader className="space-y-3">
                <div className="flex items-start justify-between gap-3">
                  <div className={`flex h-10 w-10 items-center justify-center rounded-xl ${active ? "bg-primary/10 text-primary" : "bg-muted text-muted-foreground"}`}>
                    <Icon className="h-5 w-5" />
                  </div>
                  <Badge variant={service.status === "Active" ? "default" : service.status === "Unavailable" ? "destructive" : "secondary"}>{service.status}</Badge>
                </div>
                <div>
                  <CardTitle className="text-base">{service.name}</CardTitle>
                  <p className="mt-1 text-sm text-muted-foreground">{service.description}</p>
                </div>
              </CardHeader>
              <CardContent className="flex items-center gap-2">
                {service.action ? (
                  <Button asChild size="sm">
                    <Link href={service.action.href}>{service.action.label}</Link>
                  </Button>
                ) : (
                  <p className="text-xs text-muted-foreground">{service.note}</p>
                )}
                {service.secondary ? (
                  <Button asChild size="sm" variant="outline">
                    <Link href={service.secondary.href}>{service.secondary.label}</Link>
                  </Button>
                ) : null}
              </CardContent>
            </Card>
          );
        })}
      </div>
    </div>
  );
}
