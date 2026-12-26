"use client";

import { Loader2, Plus, Save, Trash2 } from "lucide-react";
import type { NotifyProfile, NotifyProviderCatalog } from "@/api/system";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Switch } from "@/components/ui/switch";
import { CHANNEL_META, type NotifyChannel } from "@/lib/notify-channels";
import type { ShownProfile } from "@/lib/notify-profile-drafts";

const SECRET_FIELD = /password|secret|token|key|credentials/;

interface Props {
  channel: NotifyChannel;
  profiles: ShownProfile[];
  catalog: NotifyProviderCatalog[];
  busy: string | null;
  onAdd: () => void;
  onEdit: (key: string, update: (p: NotifyProfile) => NotifyProfile) => void;
  onSave: (shown: ShownProfile) => void;
  onRemove: (shown: ShownProfile) => void;
}

/** The provider accounts of one channel; secrets come back masked and stay unchanged unless retyped. */
export function NotifyProviderCard({ channel, profiles, catalog, busy, onAdd, onEdit, onSave, onRemove }: Props) {
  const meta = CHANNEL_META[channel];
  const Icon = meta.icon;
  const options = catalog.filter((p) => p.channels.includes(channel.toLowerCase()));
  const byId = Object.fromEntries(catalog.map((p) => [p.id, p]));

  return (
    <Card>
      <CardHeader className="flex-row items-start justify-between space-y-0">
        <div>
          <CardTitle className="flex items-center gap-2 text-base"><Icon className="h-4 w-4" aria-hidden="true" />{meta.label} providers</CardTitle>
          <CardDescription>One or more accounts for {meta.label.toLowerCase()}; the default one sends.</CardDescription>
        </div>
        <Button variant="outline" size="sm" onClick={onAdd} disabled={options.length === 0}><Plus className="h-4 w-4" />Add provider</Button>
      </CardHeader>
      <CardContent className="space-y-4">
        {profiles.length === 0 ? <p className="text-sm text-muted-foreground">No {meta.label.toLowerCase()} provider yet.</p> : null}
        {profiles.map((shown) => {
          const { key, profile: p } = shown;
          return (
            <div key={key} className="space-y-3 rounded-lg border p-4">
              <div className="grid gap-3 md:grid-cols-4">
                <div className="space-y-1">
                  <Label htmlFor={`${key}-name`}>Name</Label>
                  <Input id={`${key}-name`} value={p.name} onChange={(e) => onEdit(key, (x) => ({ ...x, name: e.target.value }))} />
                </div>
                <div className="space-y-1">
                  <Label htmlFor={`${key}-provider`}>Provider</Label>
                  <select id={`${key}-provider`} className="flex h-9 w-full rounded-md border border-input bg-transparent px-3 py-1 text-sm"
                    value={p.provider} onChange={(e) => onEdit(key, (x) => ({ ...x, provider: e.target.value, config: {} }))}>
                    {options.map((o) => <option key={o.id} value={o.id}>{o.name}</option>)}
                  </select>
                </div>
                <div className="flex items-end gap-4">
                  <label className="flex items-center gap-2 text-sm"><Switch checked={p.enabled} onCheckedChange={(v) => onEdit(key, (x) => ({ ...x, enabled: v }))} />Enabled</label>
                  <label className="flex items-center gap-2 text-sm"><Switch checked={p.is_default} onCheckedChange={(v) => onEdit(key, (x) => ({ ...x, is_default: v }))} />Default</label>
                </div>
                <div className="flex items-end justify-end gap-2">
                  <Button variant="outline" size="sm" onClick={() => onSave(shown)} disabled={busy === `save:${key}`}>
                    {busy === `save:${key}` ? <Loader2 className="h-4 w-4 animate-spin" /> : <Save className="h-4 w-4" />}Save
                  </Button>
                  <Button variant="ghost" size="sm" onClick={() => onRemove(shown)} disabled={busy === `delete:${key}`} aria-label="Remove provider">
                    <Trash2 className="h-4 w-4 text-destructive" />
                  </Button>
                </div>
              </div>
              <div className="grid gap-3 md:grid-cols-2">
                {(byId[p.provider]?.fields ?? []).map((field) => (
                  <div key={field} className="space-y-1">
                    <Label htmlFor={`${key}-${field}`}>{field}</Label>
                    <Input id={`${key}-${field}`} type={SECRET_FIELD.test(field) ? "password" : "text"} autoComplete="off"
                      value={p.config?.[field] ?? ""}
                      placeholder={SECRET_FIELD.test(field) ? "Leave as is to keep the stored secret" : ""}
                      onChange={(e) => onEdit(key, (x) => ({ ...x, config: { ...(x.config ?? {}), [field]: e.target.value } }))} />
                  </div>
                ))}
              </div>
            </div>
          );
        })}
      </CardContent>
    </Card>
  );
}
