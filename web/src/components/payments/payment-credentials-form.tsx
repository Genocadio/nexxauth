"use client";

import { useState } from "react";
import { Plus, Trash2 } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";

type Row = { id: number; key: string; value: string };

const KEY_PATTERN = /^[A-Za-z][A-Za-z0-9_]{0,49}$/;

/**
 * Write-only provider credentials: the tenant types field names and values,
 * which are sent once and never shown again.
 */
export function PaymentCredentialsForm({ pending, onSubmit, onCancel }: {
  pending: boolean;
  onSubmit: (credentials: Record<string, string>) => void;
  onCancel: () => void;
}) {
  const [rows, setRows] = useState<Row[]>([{ id: 0, key: "apiKey", value: "" }]);
  const [nextId, setNextId] = useState(1);

  const edit = (id: number, change: Partial<Row>) =>
    setRows((current) => current.map((r) => (r.id === id ? { ...r, ...change } : r)));
  const filled = rows.filter((r) => r.key.trim() && r.value);
  const invalidKey = filled.find((r) => !KEY_PATTERN.test(r.key.trim()));

  const submit = () => onSubmit(Object.fromEntries(filled.map((r) => [r.key.trim(), r.value])));

  return (
    <div className="space-y-2 rounded-md border p-3">
      {rows.map((r) => (
        <div key={r.id} className="flex gap-2">
          <Input aria-label="Field name" placeholder="field" value={r.key} className="w-36 font-mono text-xs"
            onChange={(e) => edit(r.id, { key: e.target.value })} />
          <Input aria-label={`Value for ${r.key || "field"}`} type="password" autoComplete="off" placeholder="value"
            value={r.value} onChange={(e) => edit(r.id, { value: e.target.value })} />
          <Button type="button" size="icon" variant="ghost" aria-label="Remove field" disabled={rows.length === 1}
            onClick={() => setRows((current) => current.filter((x) => x.id !== r.id))}>
            <Trash2 className="h-4 w-4" />
          </Button>
        </div>
      ))}
      {invalidKey ? (
        <p className="text-xs text-destructive">Field names start with a letter and use letters, digits or _.</p>
      ) : null}
      <div className="flex flex-wrap items-center gap-2">
        <Button type="button" size="sm" variant="outline" onClick={() => {
          setRows((current) => [...current, { id: nextId, key: "", value: "" }]);
          setNextId((n) => n + 1);
        }}>
          <Plus className="mr-1 h-4 w-4" />Field
        </Button>
        <div className="ml-auto flex gap-2">
          <Button type="button" size="sm" variant="ghost" onClick={onCancel}>Cancel</Button>
          <Button type="button" size="sm" disabled={pending || filled.length === 0 || !!invalidKey} onClick={submit}>
            Save credentials
          </Button>
        </div>
      </div>
      <p className="text-xs text-muted-foreground">Stored encrypted. They are never shown again, only replaced or removed.</p>
    </div>
  );
}
