"use client";

import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import type { Schemas } from "@/types/schema";

export type ProviderField = Schemas["PaymentProviderField"];
export type ProviderKeyState = Schemas["PaymentKeyState"];

/**
 * The keys one payment provider needs, asked for as the provider describes
 * them. Secrets are write-only: when keys are already saved, a blank secret
 * keeps the saved one. Visible values show what is saved (`saved`), or the
 * provider's default.
 */
export function PaymentCredentialsForm({ fields, saved, hasSaved, pending, submitLabel = "Save keys", onSubmit, onCancel }: {
  fields: ProviderField[];
  saved?: ProviderKeyState[];
  /** Keys are already saved, so blank fields keep their saved value. */
  hasSaved: boolean;
  pending: boolean;
  submitLabel?: string;
  onSubmit: (credentials: Record<string, string>) => void;
  onCancel?: () => void;
}) {
  const [values, setValues] = useState<Record<string, string>>(() =>
    Object.fromEntries(fields.map((f) => {
      const state = saved?.find((s) => s.key === f.key);
      return [f.key, f.secret ? "" : (state?.value ?? f.defaultValue ?? "")];
    })),
  );
  const isSet = (key: string) => hasSaved && (saved?.find((s) => s.key === key)?.set ?? true);
  const missing = fields.filter((f) => f.required && !values[f.key]?.trim() && !isSet(f.key));
  const badFormat = fields.filter((f) => {
    const value = values[f.key]?.trim();
    return f.pattern && value ? !new RegExp(`^(?:${f.pattern})$`).test(value) : false;
  });

  return (
    <form className="space-y-3 rounded-md border p-3" onSubmit={(e) => {
      e.preventDefault();
      onSubmit(Object.fromEntries(fields.map((f) => [f.key, values[f.key]?.trim() ?? ""])));
    }}>
      {fields.map((f) => {
        const id = `provider-field-${f.key}`;
        const set = isSet(f.key);
        return (
          <div key={f.key} className="space-y-1">
            <Label htmlFor={id}>{f.label}</Label>
            {f.options.length > 0 ? (
              <Select value={values[f.key]} onValueChange={(v) => setValues((c) => ({ ...c, [f.key]: v }))}>
                <SelectTrigger id={id}><SelectValue /></SelectTrigger>
                <SelectContent>
                  {f.options.map((o) => <SelectItem key={o} value={o}>{o}</SelectItem>)}
                </SelectContent>
              </Select>
            ) : (
              <Input id={id} type={f.secret ? "password" : "text"} autoComplete="off"
                placeholder={f.secret && set ? "Saved — leave blank to keep" : (f.defaultValue ?? "")}
                aria-invalid={badFormat.includes(f) || undefined}
                value={values[f.key] ?? ""} onChange={(e) => setValues((c) => ({ ...c, [f.key]: e.target.value }))} />
            )}
            {f.help ? <p className="text-xs text-muted-foreground">{f.help}</p> : null}
            {badFormat.includes(f) ? <p className="text-xs text-destructive">Not in the expected format.</p> : null}
          </div>
        );
      })}
      <div className="flex flex-wrap items-center justify-end gap-2">
        {onCancel ? <Button type="button" size="sm" variant="ghost" onClick={onCancel}>Cancel</Button> : null}
        <Button type="submit" size="sm" disabled={pending || missing.length > 0 || badFormat.length > 0}>
          {submitLabel}
        </Button>
      </div>
      <p className="text-xs text-muted-foreground">
        Stored encrypted. Secret keys are never shown again, only replaced or removed.
      </p>
    </form>
  );
}
