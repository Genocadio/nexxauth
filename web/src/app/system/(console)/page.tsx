"use client";

import Link from "next/link";
import { Bell, Building2, KeyRound, Layers, Users } from "lucide-react";
import { PageHeader } from "@/components/shared/page-header";
import { StatCard } from "@/components/shared/stat-card";
import { Badge } from "@/components/ui/badge";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useSystemOverview, useSystemPlatforms } from "@/hooks/use-system";

function total(counts: Record<string, number> | undefined): number {
  return Object.values(counts ?? {}).reduce((a, b) => a + b, 0);
}

/** The system owner's home: installation totals and every platform. */
export default function SystemOverviewPage() {
  const overview = useSystemOverview().data;
  const platforms = useSystemPlatforms();
  const notify = overview?.notificationsLast24h;

  return (
    <>
      <PageHeader title="Platforms" description="Every platform on this installation. Open one to switch its services, members and clients." />
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-5">
        <StatCard icon={Layers} label="Platforms" value={overview?.platforms ?? "–"} />
        <StatCard icon={Building2} label="Organisations" value={overview?.organisations ?? "–"} />
        <StatCard icon={Users} label="Users" value={overview?.organisationUsers ?? "–"} sub={`${overview?.platformUsers ?? "–"} console accounts`} />
        <StatCard icon={KeyRound} label="Clients" value={overview?.clients ?? "–"} />
        <StatCard icon={Bell} label="Messages, 24 h" value={overview ? total(notify) : "–"}
          sub={overview?.nexxnotifyConfigured === false ? "NexxNotify not connected" : `${notify?.FAILED ?? 0} failed`} />
      </div>
      <Card>
        <CardHeader><CardTitle className="text-base">All platforms</CardTitle></CardHeader>
        <CardContent className="p-0">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Platform</TableHead>
                <TableHead className="text-right">Organisations</TableHead>
                <TableHead className="text-right">Members</TableHead>
                <TableHead className="text-right">Users</TableHead>
                <TableHead className="text-right">Clients</TableHead>
                <TableHead>Services</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {(platforms.data ?? []).map((p) => (
                <TableRow key={p.slug}>
                  <TableCell>
                    <Link href={`/system/platforms/${encodeURIComponent(p.slug)}`} className="font-medium hover:underline">{p.name}</Link>
                    <span className="block font-mono text-xs text-muted-foreground">{p.slug}</span>
                  </TableCell>
                  <TableCell className="text-right tabular-nums">{p.organisations}</TableCell>
                  <TableCell className="text-right tabular-nums">{p.members}</TableCell>
                  <TableCell className="text-right tabular-nums">{p.organisationUsers}</TableCell>
                  <TableCell className="text-right tabular-nums">{p.clients}</TableCell>
                  <TableCell className="space-x-1">
                    <Badge variant={p.nexxnotifyEnabled ? "default" : "secondary"}>Notify {p.nexxnotifyEnabled ? "on" : "off"}</Badge>
                    <Badge variant={p.nexxpayEnabled ? "default" : "secondary"}>Pay {p.nexxpayEnabled ? "on" : "off"}</Badge>
                  </TableCell>
                </TableRow>
              ))}
              {platforms.data?.length === 0 ? (
                <TableRow><TableCell colSpan={6} className="text-center text-sm text-muted-foreground">No platforms yet.</TableCell></TableRow>
              ) : null}
            </TableBody>
          </Table>
        </CardContent>
      </Card>
    </>
  );
}
