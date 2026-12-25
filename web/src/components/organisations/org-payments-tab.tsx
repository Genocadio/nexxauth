"use client";

import { Fragment, useState } from "react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { PAYMENT_METHOD_LABELS, type Payment } from "@/api/nexxpay";
import { PaymentHistory } from "@/components/payments/payment-history";
import { NexxpayModeBanner } from "@/components/payments/nexxpay-mode-banner";
import { OrgPaymentMethodCard } from "@/components/payments/org-payment-method-card";
import { PaymentsNeedingReview } from "@/components/payments/payments-needing-review";
import { TestPaymentDialog } from "@/components/payments/test-payment-dialog";
import { usePlatformRole } from "@/hooks/queries";
import { useOrgPaymentList, useOrgPayments } from "@/hooks/use-nexxpay";
import { getErrorMessage } from "@/types/errors";

const STATUS_VARIANT = {
  SUCCEEDED: "default",
  PENDING: "secondary",
  FAILED: "destructive",
  EXPIRED: "outline",
} as const;

export function OrgPaymentsTab({ organisationId }: { organisationId: number }) {
  const config = useOrgPayments(organisationId);
  const canEdit = usePlatformRole() === "SUPER_USER";

  if (config.isLoading) return <p className="text-sm text-muted-foreground">Loading…</p>;
  if (config.error || !config.data) {
    return <p className="text-sm text-destructive">{getErrorMessage(config.error)}</p>;
  }
  const { data } = config;
  const ready = data.methods.filter((m) => m.ready).map((m) => m.method);

  return (
    <div className="space-y-4">
      <div>
        <h2 className="text-base font-medium">Payments</h2>
        <p className="text-sm text-muted-foreground">
          How this organisation collects payments. Its backend creates them with a server client:{" "}
          <code className="font-mono text-xs">POST /organisations/payments</code>.
        </p>
      </div>
      <NexxpayModeBanner enabled={data.enabled} sandbox={data.sandbox} currencies={data.currencies} />
      <PaymentsNeedingReview organisationId={organisationId} canEdit={canEdit} />
      <div className="grid gap-4 md:grid-cols-2 xl:grid-cols-3">
        {data.methods.map((m) => (
          <OrgPaymentMethodCard key={m.method} organisationId={organisationId} method={m} canEdit={canEdit} />
        ))}
      </div>
      <Card>
        <CardHeader className="flex flex-row items-start justify-between gap-3">
          <div>
            <CardTitle className="text-base">Recent payments</CardTitle>
            <CardDescription>The latest 20 payments for this organisation.</CardDescription>
          </div>
          {canEdit && data.enabled && data.sandbox ? (
            <TestPaymentDialog organisationId={organisationId} methods={ready} currencies={data.currencies} />
          ) : null}
        </CardHeader>
        <CardContent><PaymentList organisationId={organisationId} /></CardContent>
      </Card>
    </div>
  );
}

function PaymentList({ organisationId }: { organisationId: number }) {
  const payments = useOrgPaymentList(organisationId);
  if (payments.isLoading) return <p className="text-sm text-muted-foreground">Loading…</p>;
  if (payments.error) return <p className="text-sm text-destructive">{getErrorMessage(payments.error)}</p>;
  const rows = payments.data?.content ?? [];
  if (rows.length === 0) return <p className="text-sm text-muted-foreground">No payments yet.</p>;
  return (
    <Table>
      <TableHeader>
        <TableRow>
          <TableHead>When</TableHead>
          <TableHead>Method</TableHead>
          <TableHead className="text-right">Amount</TableHead>
          <TableHead>Payer</TableHead>
          <TableHead>Reference</TableHead>
          <TableHead>Status</TableHead>
          <TableHead><span className="sr-only">History</span></TableHead>
        </TableRow>
      </TableHeader>
      <TableBody>
        {rows.map((p) => <PaymentRow key={p.id} organisationId={organisationId} payment={p} />)}
      </TableBody>
    </Table>
  );
}

function PaymentRow({ organisationId, payment: p }: { organisationId: number; payment: Payment }) {
  const [open, setOpen] = useState(false);
  return (
    <Fragment>
      <TableRow>
        <TableCell className="whitespace-nowrap text-xs">{new Date(p.createdAt).toLocaleString()}</TableCell>
        <TableCell>{PAYMENT_METHOD_LABELS[p.method]}{p.mode === "BYOK" ? " · own keys" : ""}</TableCell>
        <TableCell className="text-right font-mono">{p.amount.toLocaleString()} {p.currency}</TableCell>
        <TableCell className="font-mono text-xs">{p.payer ?? "—"}</TableCell>
        <TableCell className="text-xs">{p.reference ?? "—"}</TableCell>
        <TableCell>
          <Badge variant={STATUS_VARIANT[p.status]}>{p.status.toLowerCase()}</Badge>
          {p.sandbox ? <span className="ml-1 text-xs text-muted-foreground">sandbox</span> : null}
          {p.needsReview ? <Badge variant="outline" className="ml-1 border-warning/40 text-warning">needs review</Badge> : null}
          {p.failureReason ? <p className="mt-1 text-xs text-muted-foreground">{p.failureReason}</p> : null}
          {p.status === "PENDING" ? <p className="mt-1 text-xs text-muted-foreground">Waiting for the payer</p> : null}
        </TableCell>
        <TableCell>
          <Button variant="ghost" size="sm" aria-expanded={open} onClick={() => setOpen((v) => !v)}>
            {open ? "Hide" : "History"}
          </Button>
        </TableCell>
      </TableRow>
      {open ? (
        <TableRow>
          <TableCell colSpan={7} className="bg-muted/30">
            <PaymentHistory organisationId={organisationId} paymentId={p.id} />
          </TableCell>
        </TableRow>
      ) : null}
    </Fragment>
  );
}
