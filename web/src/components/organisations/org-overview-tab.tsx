"use client";

import { useState } from "react";
import {
  Bell,
  Building2,
  CreditCard,
  KeyRound,
  Pencil,
  ShieldCheck,
  Users,
  Wifi,
  ArrowRight,
  Boxes,
} from "lucide-react";
import Link from "next/link";
import { ErrorState } from "@/components/shared/error-state";
import { FormField } from "@/components/shared/form-field";
import { TableSkeleton } from "@/components/shared/loading";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { StatCard } from "@/components/shared/stat-card";
import { useUpdateOrganisation } from "@/hooks/mutations";
import {
  useNexxnotifyStatus,
  useOrganisation,
  useOrgClients,
  useOrgKeys,
  useOrgSessionSummary,
  useOrgUserSummary,
} from "@/hooks/queries";
import { useForm } from "@/hooks/use-form";
import { formatDate } from "@/lib/constants";
import { updateOrganisationSchema } from "@/lib/validation";

interface OrgOverviewTabProps {
  platformSlug: string;
  organisationId: number;
}

export function OrgOverviewTab({ platformSlug, organisationId }: OrgOverviewTabProps) {
  const org = useOrganisation(organisationId);
  const userSummary = useOrgUserSummary(organisationId);
  // Live accounts: deleted ones are waiting to be purged.
  const userCount = userSummary.data ? userSummary.data.active + userSummary.data.deactivated : 0;
  const keys = useOrgKeys(organisationId);
  const clients = useOrgClients(organisationId);
  const nexxnotify = useNexxnotifyStatus();
  const notifyAvailable = nexxnotify.data?.available === true;
  const notifyChecking = nexxnotify.isLoading;

  const [editOpen, setEditOpen] = useState(false);
  const update = useUpdateOrganisation(platformSlug, organisationId);

  const form = useForm(updateOrganisationSchema, {
    name: org.data?.name ?? "",
    description: org.data?.description ?? "",
  });

  const sessionSummary = useOrgSessionSummary(organisationId);
  const loadingSessions = sessionSummary.isLoading;
  const sessionStats = sessionSummary.data ?? { active: 0, total: 0 };

  if (org.isLoading) return <TableSkeleton rows={4} columns={2} />;
  if (org.isError || !org.data) return <ErrorState error={org.error ?? new Error("Organisation not found")} onRetry={() => org.refetch()} />;

  const data = org.data;
  const orgBase = `/console/organisations/${data.slug}`;

  const services = [
    {
      id: "nexxauth",
      name: "Nexxauth",
      description: "Identity, authentication, users, roles, sessions, and security policies.",
      icon: ShieldCheck,
      status: "Active" as const,
      href: `${orgBase}?tab=users`,
      meta: [
        { label: "Users", value: String(userCount) },
        { label: "Active sessions", value: loadingSessions ? "…" : String(sessionStats.active) },
        { label: "Clients", value: String(clients.data?.length ?? 0) },
      ],
    },
    {
      id: "nexxnotify",
      name: "Nexxnotify",
      description: "Notifications, OTP delivery, and messaging across channels. Global channel config is available only when the service is running.",
      icon: Bell,
      status: (notifyChecking ? "Checking" : notifyAvailable ? "Active" : "Unavailable") as "Active" | "Unavailable" | "Checking",
      href: notifyAvailable ? `/console/services/nexxnotify` : null,
      meta: [],
    },
    {
      id: "nexxpay",
      name: "Nexxpay",
      description: "Payments, billing, and transaction management.",
      icon: CreditCard,
      status: "Coming soon" as const,
      href: null,
      meta: [],
    },
  ];

  return (
    <div className="space-y-6">
      <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
        <StatCard
          icon={Boxes}
          label="Services"
          value={notifyAvailable ? 2 : 1}
          sub={notifyAvailable ? "2 active · 1 coming soon" : "1 active · 1 unavailable · 1 coming soon"}
        />
        <StatCard
          icon={Users}
          label="Nexxauth users"
          value={userCount}
          sub="in this organisation"
        />
        <StatCard
          icon={Wifi}
          label="Active sessions"
          value={loadingSessions ? "…" : sessionStats.active}
          sub={`${sessionStats.total} total`}
        />
        <StatCard
          icon={KeyRound}
          label="Signing keys"
          value={keys.data?.length ?? 0}
          sub={(keys.data?.length ?? 0) > 0 ? "configured" : "none yet"}
        />
      </div>

      <div className="grid gap-6 lg:grid-cols-5">
        <Card className="lg:col-span-3">
          <CardHeader className="pb-3">
            <CardTitle className="text-base">Services</CardTitle>
            <p className="text-sm text-muted-foreground">
              Manage the Nexxserve products enabled for this organisation.
            </p>
          </CardHeader>
          <CardContent className="space-y-3">
            {services.map((service) => {
              const Icon = service.icon;
              const active = service.status === "Active";
              return (
                <div
                  key={service.id}
                  className="flex flex-col gap-3 rounded-xl border p-4 sm:flex-row sm:items-start sm:justify-between"
                >
                  <div className="flex min-w-0 gap-3">
                    <div className={`flex h-10 w-10 shrink-0 items-center justify-center rounded-xl ${active ? "bg-primary/10 text-primary" : "bg-muted text-muted-foreground"}`}>
                      <Icon className="h-5 w-5" />
                    </div>
                    <div className="min-w-0">
                      <div className="flex items-center gap-2">
                        <p className="text-sm font-medium">{service.name}</p>
                        <Badge variant={service.status === "Active" ? "default" : service.status === "Unavailable" ? "destructive" : "secondary"}>{service.status}</Badge>
                      </div>
                      <p className="mt-1 text-sm text-muted-foreground">{service.description}</p>
                      {service.meta.length > 0 ? (
                        <div className="mt-3 flex flex-wrap gap-2">
                          {service.meta.map((m) => (
                            <span key={m.label} className="rounded-md bg-muted px-2 py-1 text-[11px] text-muted-foreground">
                              <span className="font-medium text-foreground">{m.value}</span> {m.label}
                            </span>
                          ))}
                        </div>
                      ) : null}
                    </div>
                  </div>
                  <div className="flex shrink-0 items-center gap-2 sm:pt-1">
                    {service.href ? (
                      <Button asChild size="sm" variant="outline">
                        <Link href={service.href}>
                          Manage <ArrowRight className="ml-1 h-3.5 w-3.5" />
                        </Link>
                      </Button>
                    ) : (
                      <span className="text-xs text-muted-foreground">{service.status === "Unavailable" ? "Service unavailable" : "Not available yet"}</span>
                    )}
                  </div>
                </div>
              );
            })}
          </CardContent>
        </Card>

        <Card className="lg:col-span-2">
          <CardHeader>
            <CardTitle className="flex items-center justify-between text-base">
              <span className="flex items-center gap-2">
                <div className="flex h-7 w-7 items-center justify-center rounded-lg bg-muted text-primary">
                  <Building2 className="h-3.5 w-3.5" />
                </div>
                Organisation details
              </span>
              <Button variant="outline" size="sm" className="gap-2" onClick={() => setEditOpen(true)}>
                <Pencil className="h-3.5 w-3.5" /> Edit
              </Button>
            </CardTitle>
          </CardHeader>
          <CardContent className="space-y-2 text-sm">
            <DetailRow label="Name" value={data.name} />
            <DetailRow label="Slug" value={data.slug} mono />
            <DetailRow label="Description" value={data.description ?? "—"} />
            <DetailRow label="Login identifier" value={data.useEmailAsUsername ? "Email" : "Username"} />
            <DetailRow label="Created" value={formatDate(data.createdAt)} />
            <div className="pt-3">
              <Button asChild variant="ghost" size="sm" className="px-0 text-muted-foreground">
                <Link href={`${orgBase}?tab=settings`}>Open organisation settings <ArrowRight className="ml-1 h-3.5 w-3.5" /></Link>
              </Button>
            </div>
          </CardContent>
        </Card>
      </div>

      <Dialog open={editOpen} onOpenChange={(next) => !update.isPending && setEditOpen(next)}>
        <DialogContent className="sm:max-w-md">
          <DialogHeader>
            <DialogTitle>Edit organisation</DialogTitle>
            <DialogDescription>Update organisation name or description. The slug cannot be changed.</DialogDescription>
          </DialogHeader>
          <form
            id="org-edit-form"
            onSubmit={form.handleSubmit(async (values) => {
              await update.mutateAsync({
                name: values.name.trim() || undefined,
                description: values.description?.trim() || undefined,
              });
              setEditOpen(false);
            })}
            className="space-y-4"
          >
            <FormField label="Name" htmlFor="oe-name" error={form.errors.name}>
              <Input id="oe-name" value={form.values.name} onChange={(e) => form.setValue("name", e.target.value)} />
            </FormField>
            <FormField label="Description" htmlFor="oe-description" error={form.errors.description}>
              <Textarea id="oe-description" rows={3} value={form.values.description} onChange={(e) => form.setValue("description", e.target.value)} />
            </FormField>
            {form.submitError ? (
              <p className="rounded-md bg-destructive/10 px-3 py-2 text-sm text-destructive">{form.submitError}</p>
            ) : null}
          </form>
          <DialogFooter>
            <Button type="submit" form="org-edit-form" disabled={update.isPending}>
              Save changes
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  );
}

function DetailRow({ label, value, mono }: { label: string; value: string; mono?: boolean }) {
  return (
    <div className="flex items-center justify-between gap-4 border-b py-2 last:border-0">
      <span className="text-muted-foreground">{label}</span>
      <span className={mono ? "font-mono text-xs" : "font-medium"}>{value}</span>
    </div>
  );
}
