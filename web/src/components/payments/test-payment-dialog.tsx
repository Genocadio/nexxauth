"use client";

import { useState } from "react";
import { toast } from "sonner";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { PAYMENT_METHOD_LABELS, type PaymentMethod } from "@/api/nexxpay";
import { useOrgPaymentMutations } from "@/hooks/use-nexxpay";
import { getErrorMessage } from "@/types/errors";

/** A simulated payment from the console, to try a tenant's setup in the sandbox. */
export function TestPaymentDialog({ organisationId, methods, currencies }: {
  organisationId: number;
  methods: PaymentMethod[];
  currencies: string[];
}) {
  const { createPayment } = useOrgPaymentMutations(organisationId);
  const [open, setOpen] = useState(false);
  // The choice falls back to the first ready method: the dialog is mounted
  // before any method is ready, and a method can stop being ready.
  const [picked, setMethod] = useState<PaymentMethod>();
  const method = picked && methods.includes(picked) ? picked : methods[0];
  const [currency, setCurrency] = useState(currencies[0]);
  const [amount, setAmount] = useState("1000");
  const [payer, setPayer] = useState("");

  const submit = async () => {
    if (!method) return;
    try {
      const payment = await createPayment.mutateAsync({
        method, currency, amount: Number(amount), payer: payer.trim() || undefined, reference: "console-test",
      });
      toast.success(`Test payment ${payment.status.toLowerCase()}`);
      setOpen(false);
    } catch (e) {
      toast.error(getErrorMessage(e));
    }
  };

  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild>
        <Button size="sm" variant="outline" disabled={methods.length === 0}>Test payment</Button>
      </DialogTrigger>
      <DialogContent>
        <DialogHeader><DialogTitle>Sandbox test payment</DialogTitle></DialogHeader>
        <div className="grid gap-3">
          <div className="grid gap-1.5">
            <Label>Method</Label>
            <Select value={method} onValueChange={(v) => setMethod(v as PaymentMethod)}>
              <SelectTrigger aria-label="Method"><SelectValue /></SelectTrigger>
              <SelectContent>
                {methods.map((m) => <SelectItem key={m} value={m}>{PAYMENT_METHOD_LABELS[m]}</SelectItem>)}
              </SelectContent>
            </Select>
          </div>
          <div className="grid grid-cols-[1fr_7rem] gap-2">
            <div className="grid gap-1.5">
              <Label htmlFor="test-amount">Amount</Label>
              <Input id="test-amount" inputMode="numeric" value={amount} onChange={(e) => setAmount(e.target.value)} />
            </div>
            <div className="grid gap-1.5">
              <Label>Currency</Label>
              <Select value={currency} onValueChange={setCurrency}>
                <SelectTrigger aria-label="Currency"><SelectValue /></SelectTrigger>
                <SelectContent>{currencies.map((c) => <SelectItem key={c} value={c}>{c}</SelectItem>)}</SelectContent>
              </Select>
            </div>
          </div>
          <div className="grid gap-1.5">
            <Label htmlFor="test-payer">Payer phone {method === "CARD" ? "(optional)" : ""}</Label>
            <Input id="test-payer" placeholder="+250788123456" value={payer} onChange={(e) => setPayer(e.target.value)} />
            <p className="text-xs text-muted-foreground">A number ending in 0000 is declined.</p>
          </div>
        </div>
        <DialogFooter>
          <Button disabled={createPayment.isPending || !method || !(Number(amount) > 0)} onClick={submit}>Send</Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
