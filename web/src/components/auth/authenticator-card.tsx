"use client";

import { useEffect, useState } from "react";
import { Copy, KeyRound, Loader2, Smartphone } from "lucide-react";
import QRCode from "qrcode";
import { toast } from "sonner";
import { useQueryClient } from "@tanstack/react-query";
import { authApi } from "@/api/auth";
import { FadeIn } from "@/components/shared/fade-in";
import { FormField } from "@/components/shared/form-field";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { queryKeys } from "@/lib/query-keys";
import { setPlatformUser } from "@/store/authSlice";
import { useAppDispatch } from "@/store/store";
import type { AuthenticatorSetupResponse, PlatformUserResponse } from "@/types/api";
import { getErrorMessage } from "@/types/errors";

type Stage =
  | { kind: "idle" }
  | { kind: "scan"; setup: AuthenticatorSetupResponse }
  | { kind: "codes"; codes: string[] };

/**
 * The account's authenticator app (TOTP): set it up by scanning a QR code and
 * typing its first code, keep the recovery codes shown once, replace them, or
 * remove the app. Each change is confirmed by the current password.
 */
export function AuthenticatorCard({ user }: { user: PlatformUserResponse }) {
  const dispatch = useAppDispatch();
  const queryClient = useQueryClient();
  const [stage, setStage] = useState<Stage>({ kind: "idle" });
  const [password, setPassword] = useState("");
  const [code, setCode] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [pending, setPending] = useState(false);
  const on = user.authenticatorEnabled;

  const keep = (me: PlatformUserResponse) => {
    dispatch(setPlatformUser(me));
    queryClient.setQueryData(queryKeys.me, me);
  };

  const run = async (action: () => Promise<void>) => {
    setPending(true);
    setError(null);
    try {
      await action();
    } catch (e) {
      setError(getErrorMessage(e));
    } finally {
      setPending(false);
    }
  };

  const begin = () =>
    run(async () => {
      const setup = await authApi.setUpAuthenticator({ currentPassword: password });
      setPassword("");
      setStage({ kind: "scan", setup });
    });

  const confirm = () =>
    run(async () => {
      const { codes } = await authApi.confirmAuthenticator({ code });
      setCode("");
      setStage({ kind: "codes", codes });
      keep(await authApi.me());
      toast.success("Authenticator app added");
    });

  const replaceCodes = () =>
    run(async () => {
      const { codes } = await authApi.replaceRecoveryCodes({ currentPassword: password });
      setPassword("");
      setStage({ kind: "codes", codes });
      keep(await authApi.me());
    });

  const remove = () =>
    run(async () => {
      keep(await authApi.removeAuthenticator({ currentPassword: password }));
      setPassword("");
      toast.success("Authenticator app removed");
    });

  return (
    <FadeIn delay={0.06}>
      <Card>
        <CardHeader>
          <CardTitle className="flex items-center gap-2 text-base">
            <Smartphone className="h-4 w-4 text-primary" /> Authenticator app
            {on ? <Badge variant="outline" className="border-success/30 bg-success/10 text-success">On</Badge> : null}
          </CardTitle>
          <CardDescription>
            {on
              ? `Every sign-in asks for a code from your app. ${user.recoveryCodesLeft} recovery code${user.recoveryCodesLeft === 1 ? "" : "s"} left.`
              : "Sign in with a code from an app such as Google Authenticator, Microsoft Authenticator or 1Password. It works without email."}
          </CardDescription>
        </CardHeader>
        <CardContent className="space-y-4">
          {stage.kind === "scan" ? (
            <ScanStep
              setup={stage.setup}
              code={code}
              onCode={setCode}
              pending={pending}
              onConfirm={() => void confirm()}
              onCancel={() => {
                setStage({ kind: "idle" });
                setCode("");
                setError(null);
              }}
            />
          ) : stage.kind === "codes" ? (
            <RecoveryCodes codes={stage.codes} onDone={() => setStage({ kind: "idle" })} />
          ) : (
            <form
              onSubmit={(e) => {
                e.preventDefault();
                if (password && !on) void begin();
              }}
              className="space-y-4"
            >
              <FormField label="Current password" htmlFor="authenticator-password" hint="Confirms the change">
                <Input
                  id="authenticator-password"
                  type="password"
                  autoComplete="current-password"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                />
              </FormField>
              <div className="flex flex-wrap justify-end gap-2">
                {on ? (
                  <>
                    <Button type="button" variant="outline" disabled={pending || !password} onClick={() => void replaceCodes()}>
                      New recovery codes
                    </Button>
                    <Button type="button" variant="outline" disabled={pending || !password} onClick={() => void remove()}>
                      Remove
                    </Button>
                  </>
                ) : (
                  <Button type="submit" disabled={pending || !password} className="gap-2">
                    {pending ? <Loader2 className="animate-spin" /> : null}
                    Set up
                  </Button>
                )}
              </div>
            </form>
          )}
          {error ? <p className="rounded-md bg-destructive/10 px-3 py-2 text-sm text-destructive">{error}</p> : null}
        </CardContent>
      </Card>
    </FadeIn>
  );
}

function ScanStep({
  setup,
  code,
  onCode,
  pending,
  onConfirm,
  onCancel,
}: {
  setup: AuthenticatorSetupResponse;
  code: string;
  onCode: (code: string) => void;
  pending: boolean;
  onConfirm: () => void;
  onCancel: () => void;
}) {
  const [qr, setQr] = useState<string | null>(null);
  useEffect(() => {
    let live = true;
    QRCode.toDataURL(setup.otpauthUri, { margin: 1, width: 200 })
      .then((url) => {
        if (live) setQr(url);
      })
      .catch(() => {
        // The key below can still be typed in by hand.
        if (live) setQr(null);
      });
    return () => {
      live = false;
    };
  }, [setup.otpauthUri]);

  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        if (code.length === 6) onConfirm();
      }}
      className="space-y-4"
    >
      <div className="flex flex-col items-center gap-4 sm:flex-row sm:items-start">
        {qr ? (
          // A data: URL made in the browser: next/image adds nothing here.
          // eslint-disable-next-line @next/next/no-img-element
          <img src={qr} alt="QR code to scan with your authenticator app" width={200} height={200} className="rounded-md border bg-white" />
        ) : (
          <div className="flex h-[200px] w-[200px] items-center justify-center rounded-md border">
            <Loader2 className="animate-spin text-muted-foreground" />
          </div>
        )}
        <div className="min-w-0 space-y-2 text-sm">
          <p>1. Scan the QR code with your authenticator app.</p>
          <p className="text-muted-foreground">Can&apos;t scan it? Enter this key instead:</p>
          <div className="flex items-center gap-1">
            <code className="break-all rounded bg-muted px-2 py-1 font-mono text-xs">{setup.secret}</code>
            <Button
              type="button"
              variant="ghost"
              size="icon"
              aria-label="Copy the key"
              onClick={() => {
                void navigator.clipboard.writeText(setup.secret).then(() => toast.success("Key copied"));
              }}
            >
              <Copy />
            </Button>
          </div>
          <p>2. Enter the 6-digit code the app shows.</p>
        </div>
      </div>
      <FormField label="Code from the app" htmlFor="authenticator-first-code">
        <Input
          id="authenticator-first-code"
          inputMode="numeric"
          autoComplete="one-time-code"
          maxLength={6}
          autoFocus
          placeholder="123456"
          className="font-mono tracking-[0.3em]"
          value={code}
          onChange={(e) => onCode(e.target.value.replace(/\D/g, ""))}
        />
      </FormField>
      <div className="flex justify-end gap-2">
        <Button type="button" variant="ghost" onClick={onCancel} disabled={pending}>
          Cancel
        </Button>
        <Button type="submit" disabled={pending || code.length !== 6} className="gap-2">
          {pending ? <Loader2 className="animate-spin" /> : null}
          Turn on
        </Button>
      </div>
    </form>
  );
}

function RecoveryCodes({ codes, onDone }: { codes: string[]; onDone: () => void }) {
  return (
    <div className="space-y-3">
      <div className="flex items-start gap-3 rounded-md border border-amber-500/30 bg-amber-500/10 px-3 py-3 text-sm">
        <KeyRound className="mt-0.5 h-4 w-4 shrink-0 text-amber-600" />
        <p>
          Save these recovery codes somewhere safe. Each signs you in once if you lose your phone. They are shown
          only now.
        </p>
      </div>
      <ul className="grid grid-cols-2 gap-2 rounded-md border bg-muted/40 p-3 font-mono text-sm">
        {codes.map((c) => (
          <li key={c}>{c}</li>
        ))}
      </ul>
      <div className="flex justify-end gap-2">
        <Button
          type="button"
          variant="outline"
          className="gap-2"
          onClick={() => {
            void navigator.clipboard.writeText(codes.join("\n")).then(() => toast.success("Recovery codes copied"));
          }}
        >
          <Copy /> Copy
        </Button>
        <Button type="button" onClick={onDone}>
          I saved them
        </Button>
      </div>
    </div>
  );
}
