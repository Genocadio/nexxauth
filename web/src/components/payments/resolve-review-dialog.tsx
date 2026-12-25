"use client";

import { toast } from "sonner";
import { FormField } from "@/components/shared/form-field";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import type { Payment } from "@/api/nexxpay";
import { useForm } from "@/hooks/use-form";
import { useResolvePaymentReview } from "@/hooks/use-nexxpay";
import { paymentReviewSchema } from "@/lib/validation";

interface ResolveReviewDialogProps {
  organisationId: number;
  payment: Payment | null;
  onClose: () => void;
}

/** Closes a payment's review with a note on how it was settled; the status never changes. */
export function ResolveReviewDialog({ organisationId, payment, onClose }: ResolveReviewDialogProps) {
  const resolve = useResolvePaymentReview(organisationId);
  const form = useForm(paymentReviewSchema, { note: "" });

  const close = () => {
    form.reset({ note: "" });
    onClose();
  };

  return (
    <Dialog open={payment !== null} onOpenChange={(open) => !open && !resolve.isPending && close()}>
      <DialogContent className="sm:max-w-md">
        <DialogHeader>
          <DialogTitle>Close review</DialogTitle>
          <DialogDescription>
            The provider reported this payment as successful after it had {payment?.status.toLowerCase()}, so money may
            have moved. Refund or reconcile it first, then say how it was settled. The note is kept in its history.
          </DialogDescription>
        </DialogHeader>
        <form
          id="resolve-review-form"
          onSubmit={form.handleSubmit(async ({ note }) => {
            if (!payment) return;
            await resolve.mutateAsync({ paymentId: payment.id, note });
            toast.success("Review closed");
            close();
          })}
        >
          <FormField label="How it was settled" htmlFor="review-note" error={form.errors.note}>
            <Input
              id="review-note"
              placeholder="Refunded via MoMo ref 1234"
              value={form.values.note}
              maxLength={200}
              onChange={(e) => form.setValue("note", e.target.value)}
            />
          </FormField>
          {form.submitError ? <p className="mt-2 text-sm text-destructive">{form.submitError}</p> : null}
        </form>
        <DialogFooter>
          <Button type="submit" form="resolve-review-form" disabled={resolve.isPending}>
            Close review
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
