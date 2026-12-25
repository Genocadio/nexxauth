"use client";

import { useState } from "react";
import { AlertTriangle } from "lucide-react";
import { Button } from "@/components/ui/button";
import { PAYMENT_METHOD_LABELS, type Payment } from "@/api/nexxpay";
import { ResolveReviewDialog } from "@/components/payments/resolve-review-dialog";
import { useOrgPaymentsNeedingReview } from "@/hooks/use-nexxpay";
import { formatDateTime } from "@/lib/constants";

/**
 * Payments a provider reported as paid after they had failed or expired. Shown only
 * while there are any: each needs a refund or reconciliation, then a closed review.
 */
export function PaymentsNeedingReview({ organisationId, canEdit }: { organisationId: number; canEdit: boolean }) {
  const review = useOrgPaymentsNeedingReview(organisationId);
  const [resolving, setResolving] = useState<Payment | null>(null);
  const rows = review.data?.content ?? [];
  if (rows.length === 0) return null;
  const total = review.data?.page.totalElements ?? rows.length;

  return (
    <div className="rounded-lg border border-warning/40 bg-warning/10 p-4">
      <div className="flex items-start gap-2.5">
        <AlertTriangle className="mt-0.5 size-4 shrink-0 text-warning" aria-hidden="true" />
        <div className="min-w-0 flex-1 space-y-3">
          <div>
            <p className="text-sm font-medium">
              {total === 1 ? "1 payment needs review" : `${total} payments need review`}
            </p>
            <p className="text-[13px] text-muted-foreground">
              The provider said these were paid after they had ended, so the payer may have been charged. Refund or
              reconcile each, then close its review.
            </p>
          </div>
          <ul className="divide-y rounded-md border bg-card">
            {rows.map((p) => (
              <li key={p.id} className="flex flex-wrap items-center justify-between gap-2 px-3 py-2 text-[13px]">
                <span className="min-w-0">
                  <span className="font-mono">{p.amount.toLocaleString()} {p.currency}</span>
                  <span className="text-muted-foreground">
                    {" "}· {PAYMENT_METHOD_LABELS[p.method]} · {p.payer ?? "no payer"} · {p.status.toLowerCase()} ·{" "}
                    {formatDateTime(p.createdAt)}
                  </span>
                </span>
                {canEdit ? (
                  <Button size="sm" variant="outline" onClick={() => setResolving(p)}>Close review</Button>
                ) : null}
              </li>
            ))}
          </ul>
        </div>
      </div>
      <ResolveReviewDialog organisationId={organisationId} payment={resolving} onClose={() => setResolving(null)} />
    </div>
  );
}
