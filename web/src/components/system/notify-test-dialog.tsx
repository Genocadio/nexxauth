"use client";

import { useState } from "react";
import { CheckCircle2, Loader2, Send, XCircle } from "lucide-react";
import { systemApi, type NotifyProfile } from "@/api/system";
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
import { Label } from "@/components/ui/label";
import { CHANNEL_META, type NotifyChannel } from "@/lib/notify-channels";
import { testRecipientHint } from "@/lib/notify-providers";
import { getErrorMessage } from "@/types/errors";

type Outcome = { ok: true; message: string } | { ok: false; message: string; detail?: string };

interface NotifyTestDialogProps {
  channel: NotifyChannel;
  /** A saved account to test (even disabled, before the channel is on); without it, the one a real send uses. */
  profile?: NotifyProfile;
  open: boolean;
  onOpenChange: (open: boolean) => void;
}

/** Sends one test message and says plainly whether it went out, with the provider's own error if not. */
export function NotifyTestDialog({ channel, profile, open, onOpenChange }: NotifyTestDialogProps) {
  const [to, setTo] = useState("");
  const [sending, setSending] = useState(false);
  const [outcome, setOutcome] = useState<Outcome | null>(null);
  const hint = testRecipientHint(channel);
  const label = CHANNEL_META[channel].label;

  const send = async () => {
    setSending(true);
    setOutcome(null);
    try {
      const res = await systemApi.testSend(channel, to.trim(), profile?.id);
      setOutcome(res.status === "sent"
        ? { ok: true, message: `Sent${res.provider ? ` through ${res.provider}` : ""}. Check that it arrived.` }
        : { ok: false, message: res.error ?? `The test was not sent (${res.status})`, detail: res.detail });
    } catch (error) {
      setOutcome({ ok: false, message: getErrorMessage(error) });
    } finally {
      setSending(false);
    }
  };

  const close = (next: boolean) => {
    if (sending) return;
    if (!next) setOutcome(null);
    onOpenChange(next);
  };

  return (
    <Dialog open={open} onOpenChange={close}>
      <DialogContent className="sm:max-w-md">
        <DialogHeader>
          <DialogTitle>Send a {label.toLowerCase()} test</DialogTitle>
          <DialogDescription>
            {profile
              ? `Through "${profile.name}", with its saved settings, even if it or the channel is off.`
              : `Through the account that real ${label.toLowerCase()} messages use.`}
          </DialogDescription>
        </DialogHeader>
        <form
          className="space-y-4"
          onSubmit={(e) => {
            e.preventDefault();
            if (to.trim()) void send();
          }}
        >
          <div className="space-y-1.5">
            <Label htmlFor="test-recipient">{hint.label}</Label>
            <Input
              id="test-recipient"
              type={hint.type}
              autoFocus
              placeholder={hint.placeholder}
              value={to}
              onChange={(e) => setTo(e.target.value)}
            />
          </div>
          {outcome ? (
            <div
              role="status"
              className={
                outcome.ok
                  ? "flex gap-2 rounded-md border border-success/30 bg-success/10 px-3 py-2 text-sm"
                  : "flex gap-2 rounded-md border border-destructive/30 bg-destructive/10 px-3 py-2 text-sm"
              }
            >
              {outcome.ok ? (
                <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0 text-success" />
              ) : (
                <XCircle className="mt-0.5 h-4 w-4 shrink-0 text-destructive" />
              )}
              <div className="min-w-0 space-y-1">
                <p className="font-medium">{outcome.message}</p>
                {!outcome.ok && outcome.detail ? (
                  <p className="break-words font-mono text-xs text-muted-foreground">{outcome.detail}</p>
                ) : null}
              </div>
            </div>
          ) : null}
          <DialogFooter>
            <Button type="button" variant="outline" onClick={() => close(false)} disabled={sending}>
              Close
            </Button>
            <Button type="submit" disabled={sending || !to.trim()}>
              {sending ? <Loader2 className="animate-spin" /> : <Send />}
              {outcome ? "Send again" : "Send test"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
