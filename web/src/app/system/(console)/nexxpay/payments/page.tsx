"use client";

import { useMemo, useState } from "react";
import { PAYMENT_METHOD_LABELS } from "@/api/nexxpay";
import type { PaymentGroupBy, SystemPayment, SystemPaymentFilter, SystemPaymentTotals } from "@/api/system";
import { PaymentEventList } from "@/components/payments/payment-history";
import { Breadcrumbs } from "@/components/shared/breadcrumbs";
import { PageHeader } from "@/components/shared/page-header";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Sheet, SheetContent, SheetDescription, SheetHeader, SheetTitle } from "@/components/ui/sheet";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { Tabs, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { useSystemPaymentEvents, useSystemPaymentSummary, useSystemPayments, useSystemPlatforms } from "@/hooks/use-system";
import { formatMinor, formatRate } from "@/lib/money";
import { getErrorMessage } from "@/types/errors";

const ALL = "all";
const ZONE = Intl.DateTimeFormat().resolvedOptions().timeZone;
const GROUPS: { value: PaymentGroupBy; label: string }[] = [
  { value: "DAY", label: "Day" },
  { value: "MONTH", label: "Month" },
  { value: "PLATFORM", label: "Platform" },
  { value: "ORGANISATION", label: "Organisation" },
  { value: "METHOD", label: "Method" },
  { value: "PROVIDER", label: "Provider" },
  { value: "SINK", label: "Lands in" },
];
const SINK_LABELS: Record<SystemPayment["sink"], string> = { NEXXPAY: "NexxPay's account", ORGANISATION: "Organisation's account" };
const STATUS_VARIANT: Record<SystemPayment["status"], "default" | "secondary" | "destructive" | "outline"> = {
  SUCCEEDED: "default",
  PENDING: "secondary",
  FAILED: "destructive",
  EXPIRED: "outline",
};

function daysAgo(days: number): string {
  const d = new Date();
  d.setDate(d.getDate() - days);
  return d.toLocaleDateString("en-CA");
}

/** Every payment on every platform: totals by period or by who, and the payments themselves. */
export default function SystemPaymentsPage() {
  const [filter, setFilter] = useState<SystemPaymentFilter>({ from: daysAgo(29), to: daysAgo(0), zone: ZONE, sandbox: false });
  const [groupBy, setGroupBy] = useState<PaymentGroupBy>("DAY");
  const [page, setPage] = useState(0);
  const [open, setOpen] = useState<SystemPayment | null>(null);
  const summary = useSystemPaymentSummary(filter, groupBy);
  const list = useSystemPayments(filter, page);
  const platforms = useSystemPlatforms();

  const change = (next: Partial<SystemPaymentFilter>) => {
    setFilter((current) => ({ ...current, ...next }));
    setPage(0);
  };
  const byLabel = (key: string, label: string) => (groupBy === "METHOD" && key in PAYMENT_METHOD_LABELS
    ? PAYMENT_METHOD_LABELS[key as keyof typeof PAYMENT_METHOD_LABELS]
    : groupBy === "SINK" && key in SINK_LABELS ? SINK_LABELS[key as SystemPayment["sink"]] : label);

  return (
    <>
      <Breadcrumbs items={[{ label: "NexxPay", href: "/system/nexxpay" }, { label: "Payments" }]} />
      <PageHeader title="Payments" description={`Every payment on every platform. Money columns count succeeded payments; days are in ${ZONE}.`} />

      <Card className="mb-6">
        <CardContent className="grid gap-3 p-4 sm:grid-cols-3 lg:grid-cols-7">
          <Field label="From"><Input type="date" value={filter.from ?? ""} onChange={(e) => change({ from: e.target.value })} /></Field>
          <Field label="To"><Input type="date" value={filter.to ?? ""} onChange={(e) => change({ to: e.target.value })} /></Field>
          <Field label="Platform">
            <Choice value={filter.platform} onChange={(v) => change({ platform: v, organisationId: undefined })}
              options={(platforms.data ?? []).map((p) => ({ value: p.slug, label: p.name }))} />
          </Field>
          <Field label="Method">
            <Choice value={filter.method} onChange={(v) => change({ method: v as SystemPaymentFilter["method"] })}
              options={Object.entries(PAYMENT_METHOD_LABELS).map(([value, label]) => ({ value, label }))} />
          </Field>
          <Field label="Status">
            <Choice value={filter.status} onChange={(v) => change({ status: v as SystemPaymentFilter["status"] })}
              options={["SUCCEEDED", "PENDING", "FAILED", "EXPIRED"].map((v) => ({ value: v, label: v.toLowerCase() }))} />
          </Field>
          <Field label="Lands in">
            <Choice value={filter.sink} onChange={(v) => change({ sink: v as SystemPaymentFilter["sink"] })}
              options={Object.entries(SINK_LABELS).map(([value, label]) => ({ value, label }))} />
          </Field>
          <Field label="Mode">
            <Select value={filter.sandbox === undefined ? ALL : String(filter.sandbox)}
              onValueChange={(v) => change({ sandbox: v === ALL ? undefined : v === "true" })}>
              <SelectTrigger><SelectValue /></SelectTrigger>
              <SelectContent>
                <SelectItem value="false">Live</SelectItem>
                <SelectItem value="true">Sandbox</SelectItem>
                <SelectItem value={ALL}>Both</SelectItem>
              </SelectContent>
            </Select>
          </Field>
        </CardContent>
      </Card>

      {summary.isError ? <p className="mb-4 text-sm text-destructive">{getErrorMessage(summary.error)}</p> : null}
      <div className="mb-6 grid gap-4 md:grid-cols-2 xl:grid-cols-3">
        {(summary.data?.totals ?? []).map((t) => <TotalsCard key={t.currency} totals={t} />)}
        {summary.data && summary.data.totals.length === 0 ? <p className="text-sm text-muted-foreground">No payments in this period.</p> : null}
      </div>

      <Card className="mb-6">
        <CardHeader className="flex flex-row flex-wrap items-center justify-between gap-2">
          <CardTitle className="text-base">Overview</CardTitle>
          <Tabs value={groupBy} onValueChange={(v) => setGroupBy(v as PaymentGroupBy)}>
            <TabsList>{GROUPS.map((g) => <TabsTrigger key={g.value} value={g.value}>{g.label}</TabsTrigger>)}</TabsList>
          </Tabs>
        </CardHeader>
        <CardContent className="overflow-x-auto">
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>{GROUPS.find((g) => g.value === groupBy)?.label}</TableHead>
                <TableHead className="text-right">Payments</TableHead>
                <TableHead className="text-right">Succeeded</TableHead>
                <TableHead className="text-right">Paid</TableHead>
                <TableHead className="text-right">Into NexxPay</TableHead>
                <TableHead className="text-right">Fees</TableHead>
                <TableHead className="text-right">Provider cost</TableHead>
                <TableHead className="text-right">NexxPay keeps</TableHead>
                <TableHead className="text-right">Owed to orgs</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {(summary.data?.rows ?? []).map((r) => (
                <TableRow key={`${r.key}-${r.currency}`}>
                  <TableCell className="font-medium">{byLabel(r.key, r.label)}</TableCell>
                  <TableCell className="text-right">{r.payments}</TableCell>
                  <TableCell className="text-right">{r.succeeded}{r.failed + r.expired > 0 ? <span className="text-muted-foreground"> · {r.failed + r.expired} failed</span> : null}</TableCell>
                  <Money value={r.amountMinor} currency={r.currency} />
                  <Money value={r.collectedMinor} currency={r.currency} />
                  <Money value={r.feeMinor} currency={r.currency} />
                  <Money value={r.providerFeeMinor} currency={r.currency} />
                  <Money value={r.marginMinor} currency={r.currency} />
                  <Money value={r.owedMinor} currency={r.currency} strong />
                </TableRow>
              ))}
            </TableBody>
          </Table>
        </CardContent>
      </Card>

      <PaymentsTable payments={list.data?.content ?? []} error={list.isError ? getErrorMessage(list.error) : null}
        onOpen={setOpen} page={page} totalPages={list.data?.page.totalPages ?? 0} total={list.data?.page.totalElements ?? 0}
        onPage={setPage} />
      <PaymentSheet payment={open} onClose={() => setOpen(null)} />
    </>
  );
}

function Field({ label, children }: { label: string; children: React.ReactNode }) {
  return <div className="space-y-1"><Label className="text-xs">{label}</Label>{children}</div>;
}

function Choice({ value, onChange, options }: {
  value: string | undefined;
  onChange: (value: string | undefined) => void;
  options: { value: string; label: string }[];
}) {
  return (
    <Select value={value ?? ALL} onValueChange={(v) => onChange(v === ALL ? undefined : v)}>
      <SelectTrigger><SelectValue /></SelectTrigger>
      <SelectContent>
        <SelectItem value={ALL}>All</SelectItem>
        {options.map((o) => <SelectItem key={o.value} value={o.value}>{o.label}</SelectItem>)}
      </SelectContent>
    </Select>
  );
}

function Money({ value, currency, strong }: { value: number; currency: string; strong?: boolean }) {
  return <TableCell className={`text-right font-mono text-xs ${strong ? "font-semibold" : ""}`}>{formatMinor(value, currency)}</TableCell>;
}

function TotalsCard({ totals: t }: { totals: SystemPaymentTotals }) {
  const items = [
    { label: "Paid", value: t.amountMinor },
    { label: "Into NexxPay's account", value: t.collectedMinor },
    { label: "Fees", value: t.feeMinor },
    { label: "Provider cost", value: t.providerFeeMinor },
    { label: "NexxPay keeps", value: t.marginMinor },
    { label: "Owed to organisations", value: t.owedMinor },
  ];
  return (
    <Card>
      <CardHeader className="pb-2">
        <CardTitle className="flex items-center justify-between text-base">
          {t.currency}
          <span className="text-xs font-normal text-muted-foreground">
            {t.payments} payments · {t.succeeded} succeeded · {t.pending} pending · {t.failed + t.expired} failed
          </span>
        </CardTitle>
      </CardHeader>
      <CardContent>
        <dl className="grid grid-cols-2 gap-x-4 gap-y-1 text-sm">
          {items.map((i) => (
            <div key={i.label} className="contents">
              <dt className="text-muted-foreground">{i.label}</dt>
              <dd className="text-right font-mono">{formatMinor(i.value, t.currency)}</dd>
            </div>
          ))}
        </dl>
      </CardContent>
    </Card>
  );
}

function PaymentsTable({ payments, error, onOpen, page, totalPages, total, onPage }: {
  payments: SystemPayment[];
  error: string | null;
  onOpen: (p: SystemPayment) => void;
  page: number;
  totalPages: number;
  total: number;
  onPage: (page: number) => void;
}) {
  return (
    <Card>
      <CardHeader className="flex flex-row items-center justify-between">
        <CardTitle className="text-base">Payments ({total})</CardTitle>
        <div className="flex items-center gap-2 text-sm">
          <Button size="sm" variant="outline" disabled={page === 0} onClick={() => onPage(page - 1)}>Newer</Button>
          <span className="text-muted-foreground">{totalPages === 0 ? 0 : page + 1} / {totalPages}</span>
          <Button size="sm" variant="outline" disabled={page + 1 >= totalPages} onClick={() => onPage(page + 1)}>Older</Button>
        </div>
      </CardHeader>
      <CardContent className="overflow-x-auto">
        {error ? <p className="text-sm text-destructive">{error}</p> : null}
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>When</TableHead>
              <TableHead>Platform · organisation</TableHead>
              <TableHead>Method</TableHead>
              <TableHead>Lands in</TableHead>
              <TableHead className="text-right">Amount</TableHead>
              <TableHead className="text-right">Fee</TableHead>
              <TableHead className="text-right">Owed</TableHead>
              <TableHead>Status</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {payments.map((p) => (
              <TableRow key={p.id} className="cursor-pointer" onClick={() => onOpen(p)}>
                <TableCell className="whitespace-nowrap text-xs">{new Date(p.createdAt).toLocaleString()}</TableCell>
                <TableCell className="text-sm">
                  {p.platformName ?? "—"} <span className="text-muted-foreground">· {p.organisationName}</span>
                </TableCell>
                <TableCell className="text-sm">{PAYMENT_METHOD_LABELS[p.method]}<span className="block text-xs text-muted-foreground">{p.provider ?? ""}</span></TableCell>
                <TableCell className="text-xs">{SINK_LABELS[p.sink]}</TableCell>
                <Money value={p.amountMinor} currency={p.currency} />
                <TableCell className="text-right font-mono text-xs">{p.feeMinor == null ? "—" : formatMinor(p.feeMinor, p.currency)}</TableCell>
                <TableCell className="text-right font-mono text-xs">{p.netMinor == null ? "—" : formatMinor(p.netMinor, p.currency)}</TableCell>
                <TableCell>
                  <Badge variant={STATUS_VARIANT[p.status]}>{p.status.toLowerCase()}</Badge>
                  {p.sandbox ? <Badge variant="outline" className="ml-1">sandbox</Badge> : null}
                  {p.needsReview ? <Badge variant="destructive" className="ml-1">review</Badge> : null}
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </CardContent>
    </Card>
  );
}

function PaymentSheet({ payment: p, onClose }: { payment: SystemPayment | null; onClose: () => void }) {
  const events = useSystemPaymentEvents(p?.id ?? null);
  const rows = useMemo(() => (p ? [
    ["Platform", `${p.platformName ?? "—"}${p.platformSlug ? ` (${p.platformSlug})` : ""}`],
    ["Organisation", `${p.organisationName} (#${p.organisationId})`],
    ["Method · provider", `${PAYMENT_METHOD_LABELS[p.method]} · ${p.provider ?? "—"}`],
    ["Lands in", `${SINK_LABELS[p.sink]} (${p.mode})`],
    ["Amount", formatMinor(p.amountMinor, p.currency)],
    ["Rate", p.feeRateBps == null ? "—" : formatRate(p.feeRateBps)],
    ["Fee", p.feeMinor == null ? "—" : formatMinor(p.feeMinor, p.currency)],
    ["Provider cost", p.providerFeeMinor == null ? "—" : formatMinor(p.providerFeeMinor, p.currency)],
    ["NexxPay keeps", p.marginMinor == null ? "—" : formatMinor(p.marginMinor, p.currency)],
    ["Owed to the organisation", p.netMinor == null ? "—" : formatMinor(p.netMinor, p.currency)],
    ["Payer", p.payer ?? "—"],
    ["Reference", p.reference ?? "—"],
    ["Status", `${p.status.toLowerCase()}${p.failureCode ? ` (${p.failureCode.toLowerCase()})` : ""}`],
    ["Completed", p.completedAt ? new Date(p.completedAt).toLocaleString() : "—"],
  ] : []), [p]);

  return (
    <Sheet open={p !== null} onOpenChange={(o) => { if (!o) onClose(); }}>
      <SheetContent className="overflow-y-auto sm:max-w-lg">
        <SheetHeader>
          <SheetTitle>Payment #{p?.id}</SheetTitle>
          <SheetDescription>{p ? new Date(p.createdAt).toLocaleString() : ""}{p?.sandbox ? " · sandbox" : ""}</SheetDescription>
        </SheetHeader>
        <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 px-4 text-sm">
          {rows.map(([k, v]) => (
            <div key={k} className="contents">
              <dt className="text-muted-foreground">{k}</dt>
              <dd className="break-all">{v}</dd>
            </div>
          ))}
        </dl>
        <div className="space-y-2 px-4 pb-4">
          <p className="text-sm font-medium">History</p>
          {events.isError ? <p className="text-xs text-destructive">{getErrorMessage(events.error)}</p> : null}
          <PaymentEventList events={events.data ?? []} />
        </div>
      </SheetContent>
    </Sheet>
  );
}
