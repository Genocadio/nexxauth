"use client";

import { use, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { Check, Loader2, Send, Trash2 } from "lucide-react";
import { systemApi, type NotifyProfile, type NotifyProviderCatalog } from "@/api/system";
import { Breadcrumbs } from "@/components/shared/breadcrumbs";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { PageHeader } from "@/components/shared/page-header";
import { NotifyTestDialog } from "@/components/system/notify-test-dialog";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardFooter, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Skeleton } from "@/components/ui/skeleton";
import { Switch } from "@/components/ui/switch";
import { Textarea } from "@/components/ui/textarea";
import { useNotifyChange, useSystemNotifyConfig } from "@/hooks/use-system";
import { CHANNEL_META, type NotifyChannel } from "@/lib/notify-channels";
import {
  SMTP_SECURITY,
  channelFromParam,
  channelSummary,
  fieldMeta,
  newProfile,
  notifyPaths,
  providerOptions,
} from "@/lib/notify-providers";
import { cn } from "@/lib/utils";
import { getErrorMessage } from "@/types/errors";

/** Third level: one provider account of a channel, added ("new") or edited. */
export default function NotifyProviderPage({ params }: { params: Promise<{ channel: string; id: string }> }) {
  const { channel: channelParam, id } = use(params);
  const channel = channelFromParam(channelParam);
  const config = useSystemNotifyConfig();

  if (!channel) {
    return (
      <p className="text-sm text-muted-foreground">
        There is no such channel.{" "}
        <Link href={notifyPaths.overview} className="text-primary hover:underline">Back to the channels</Link>
      </p>
    );
  }
  const meta = CHANNEL_META[channel];
  const isNew = id === "new";
  const summary = channelSummary(config.data, channel);
  const existing = isNew ? undefined : summary.providers.find((p) => p.id === id);
  const options = providerOptions(config.data?.provider_catalog ?? [], channel);
  const crumbs = [
    { label: "NexxNotify", href: notifyPaths.overview },
    { label: meta.label, href: notifyPaths.channel(channel) },
    { label: isNew ? "Add provider" : (existing?.name ?? "Provider") },
  ];

  if (!config.data) {
    return (
      <>
        <Breadcrumbs items={crumbs} />
        {config.isError ? (
          <p className="text-sm text-destructive">{getErrorMessage(config.error)}</p>
        ) : (
          <Skeleton className="h-80 w-full" />
        )}
      </>
    );
  }
  if (!isNew && !existing) {
    return (
      <>
        <Breadcrumbs items={crumbs} />
        <p className="text-sm text-muted-foreground">
          This provider no longer exists.{" "}
          <Link href={notifyPaths.channel(channel)} className="text-primary hover:underline">
            Back to {meta.label}
          </Link>
        </p>
      </>
    );
  }

  return (
    <>
      <Breadcrumbs items={crumbs} />
      {existing ? (
        <ProviderForm key={existing.id} channel={channel} initial={existing} catalog={options} />
      ) : (
        <NewProvider channel={channel} options={options} isFirst={summary.providers.length === 0} />
      )}
    </>
  );
}

/** A new account: choose the kind of provider, then fill in its settings. */
function NewProvider({ channel, options, isFirst }: { channel: NotifyChannel; options: NotifyProviderCatalog[]; isFirst: boolean }) {
  const meta = CHANNEL_META[channel];
  // With one kind only there is nothing to choose.
  const [kind, setKind] = useState<NotifyProviderCatalog | null>(options.length === 1 ? options[0] : null);

  if (options.length === 0) {
    return (
      <>
        <PageHeader title="Add provider" description={`This NexxNotify build has no provider for ${meta.label.toLowerCase()}.`} />
      </>
    );
  }
  if (!kind) {
    return (
      <>
        <PageHeader title={`Add a ${meta.label.toLowerCase()} provider`} description="Step 1 of 2: choose the service that sends it." />
        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
          {options.map((option) => (
            <button
              key={option.id}
              type="button"
              onClick={() => setKind(option)}
              className="rounded-xl border bg-card p-4 text-left transition-colors hover:border-primary/40 hover:bg-muted/30 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
            >
              <span className="block font-medium">{option.name}</span>
              <span className="mt-1 block text-xs text-muted-foreground">
                Needs {option.fields.map((f) => fieldMeta(f, newProfile(channel, option, isFirst), channel).label.toLowerCase()).join(", ")}
              </span>
            </button>
          ))}
        </div>
      </>
    );
  }
  return (
    <ProviderForm
      channel={channel}
      initial={newProfile(channel, kind, isFirst)}
      catalog={options}
      stepLabel={options.length > 1 ? "Step 2 of 2: its settings." : undefined}
      onChangeKind={options.length > 1 ? () => setKind(null) : undefined}
    />
  );
}

interface ProviderFormProps {
  channel: NotifyChannel;
  initial: NotifyProfile;
  catalog: NotifyProviderCatalog[];
  stepLabel?: string;
  onChangeKind?: () => void;
}

/**
 * A provider account's settings. Stored secrets come back masked: their fields
 * start empty and are only sent when retyped, so saving keeps them otherwise.
 */
function ProviderForm({ channel, initial, catalog, stepLabel, onChangeKind }: ProviderFormProps) {
  const router = useRouter();
  const meta = CHANNEL_META[channel];
  const isNew = !initial.id;
  const kind = catalog.find((p) => p.id === initial.provider);
  const [name, setName] = useState(initial.name);
  const [values, setValues] = useState<Record<string, string>>({});
  const [enabled, setEnabled] = useState(initial.enabled);
  const [isDefault, setIsDefault] = useState(initial.is_default);
  const [testing, setTesting] = useState(false);
  const [removing, setRemoving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const dirty = name !== initial.name || enabled !== initial.enabled || isDefault !== initial.is_default
    || Object.keys(values).length > 0;

  const save = useNotifyChange(
    (profile: NotifyProfile) => systemApi.saveNotifyProfile(profile),
    () => (isNew ? `${name} added: send a test from ${meta.label}` : `${name} saved`),
  );
  const remove = useNotifyChange(() => systemApi.deleteNotifyProfile(initial.id), () => `${initial.name} removed`);

  const shown = (field: string) => {
    if (field in values) return values[field];
    return fieldMeta(field, initial, channel).secret ? "" : (initial.config?.[field] ?? "");
  };
  const setField = (field: string, value: string) => setValues((v) => ({ ...v, [field]: value }));

  const submit = async () => {
    setError(null);
    // Untouched fields keep their stored (for secrets, masked) values, which NexxNotify keeps as they are.
    const config = { ...(initial.config ?? {}), ...values };
    try {
      await save.mutateAsync({ ...initial, name: name.trim() || initial.name, config, enabled, is_default: isDefault });
      router.push(notifyPaths.channel(channel));
    } catch (e) {
      setError(getErrorMessage(e));
    }
  };

  return (
    <>
      <PageHeader
        title={isNew ? `Add ${kind?.name ?? initial.provider}` : initial.name}
        description={stepLabel ?? `${kind?.name ?? initial.provider} account for ${meta.label.toLowerCase()}.`}
        actions={
          isNew ? undefined : (
            <Button variant="outline" disabled={dirty} onClick={() => setTesting(true)}
              title={dirty ? "Save first: the test uses the saved settings" : undefined}>
              <Send />
              Send test
            </Button>
          )
        }
      />
      <form
        className="space-y-6"
        onSubmit={(e) => {
          e.preventDefault();
          void submit();
        }}
      >
        <Card>
          <CardHeader>
            <CardTitle className="text-base">Account</CardTitle>
            <CardDescription>
              {kind?.name ?? initial.provider}
              {onChangeKind ? (
                <>
                  {" · "}
                  <button type="button" onClick={onChangeKind} className="text-primary hover:underline">change</button>
                </>
              ) : null}
            </CardDescription>
          </CardHeader>
          <CardContent className="space-y-4">
            <div className="space-y-1.5">
              <Label htmlFor="provider-name">Name</Label>
              <Input id="provider-name" value={name} onChange={(e) => setName(e.target.value)} placeholder="Main mail server" />
              <p className="text-xs text-muted-foreground">Only for you, to tell accounts apart.</p>
            </div>
            <div className="grid gap-4 md:grid-cols-2">
              {(kind?.fields ?? []).map((field) => {
                const f = fieldMeta(field, initial, channel);
                const id = `provider-${field}`;
                if (field === "security") {
                  return (
                    <div key={field} className="space-y-1.5">
                      <Label htmlFor={id}>{f.label}</Label>
                      <select id={id} value={shown(field)} onChange={(e) => setField(field, e.target.value)}
                        className="flex h-9 w-full rounded-md border border-input bg-transparent px-3 py-1 text-sm">
                        {SMTP_SECURITY.map((o) => <option key={o.value} value={o.value}>{o.label}</option>)}
                      </select>
                    </div>
                  );
                }
                return (
                  <div key={field} className={cn("space-y-1.5", f.multiline && "md:col-span-2")}>
                    <Label htmlFor={id}>{f.label}</Label>
                    {f.multiline ? (
                      <Textarea id={id} rows={5} className="font-mono text-xs" value={shown(field)}
                        placeholder={f.placeholder} onChange={(e) => setField(field, e.target.value)} />
                    ) : (
                      <Input id={id} type={f.secret ? "password" : "text"} autoComplete="off" value={shown(field)}
                        placeholder={f.placeholder || undefined}
                        onChange={(e) => setField(field, e.target.value)} />
                    )}
                  </div>
                );
              })}
            </div>
          </CardContent>
        </Card>

        <Card>
          <CardHeader>
            <CardTitle className="text-base">Use</CardTitle>
          </CardHeader>
          <CardContent className="space-y-4">
            <label className="flex items-start justify-between gap-4">
              <span className="space-y-0.5">
                <span className="block text-sm font-medium">Enabled</span>
                <span className="block text-xs text-muted-foreground">A disabled account never sends, but can still be tested.</span>
              </span>
              <Switch checked={enabled} onCheckedChange={setEnabled} aria-label="Enabled" />
            </label>
            <label className="flex items-start justify-between gap-4 border-t pt-4">
              <span className="space-y-0.5">
                <span className="block text-sm font-medium">Default</span>
                <span className="block text-xs text-muted-foreground">
                  The account {meta.label.toLowerCase()} is sent with. Making this the default replaces the current one.
                </span>
              </span>
              <Switch checked={isDefault} onCheckedChange={setIsDefault} aria-label="Default" />
            </label>
          </CardContent>
          <CardFooter className="flex flex-col-reverse gap-2 border-t pt-4 sm:flex-row sm:justify-between">
            {error ? <p className="text-sm text-destructive">{error}</p> : <span />}
            <div className="flex gap-2">
              <Button type="button" variant="outline" onClick={() => router.push(notifyPaths.channel(channel))} disabled={save.isPending}>
                Cancel
              </Button>
              <Button type="submit" disabled={save.isPending || (!isNew && !dirty)}>
                {save.isPending ? <Loader2 className="animate-spin" /> : <Check />}
                {isNew ? "Add provider" : "Save changes"}
              </Button>
            </div>
          </CardFooter>
        </Card>

        {!isNew ? (
          <Card className="border-destructive/30">
            <CardContent className="flex flex-col gap-3 p-5 sm:flex-row sm:items-center sm:justify-between">
              <div className="space-y-0.5">
                <p className="text-sm font-medium">Remove this provider</p>
                <p className="text-xs text-muted-foreground">Its settings and credentials are deleted from NexxNotify.</p>
              </div>
              <Button type="button" variant="outline" className="text-destructive" onClick={() => setRemoving(true)}>
                <Trash2 />
                Remove
              </Button>
            </CardContent>
          </Card>
        ) : null}
      </form>

      {testing ? (
        <NotifyTestDialog channel={channel} profile={initial} open onOpenChange={(open) => !open && setTesting(false)} />
      ) : null}
      <ConfirmDialog
        open={removing}
        onOpenChange={setRemoving}
        title={`Remove ${initial.name}?`}
        description="Its settings and credentials are deleted from NexxNotify. If it is the only account sending, the channel switches off."
        confirmLabel="Remove"
        pending={remove.isPending}
        onConfirm={async () => {
          try {
            await remove.mutateAsync(undefined);
            router.push(notifyPaths.channel(channel));
          } catch {
            setRemoving(false);
          }
        }}
      />
    </>
  );
}
