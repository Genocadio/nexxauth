"use client";

import { useEffect, useMemo, useState } from "react";
import Link from "next/link";
import { Bell, CheckCircle2, ChevronLeft, Loader2, Mail, MessageSquare, Phone, Plus, Save, Smartphone, Trash2, XCircle } from "lucide-react";
import { toast } from "sonner";
import { FadeIn } from "@/components/shared/fade-in";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Switch } from "@/components/ui/switch";
import { useNexxnotifyConfig, useNexxnotifyStatus } from "@/hooks/queries";
import { servicesApi, type NotifyConfigSnapshot, type NotifyProfile } from "@/api/services";
import { usePlatformSlug } from "@/hooks/queries";

type Channel = "email" | "sms" | "whatsapp" | "push";
const CHANNEL_META: Record<Channel, { label: string; icon: typeof Mail; description: string }> = {
  email: { label: "Email", icon: Mail, description: "Transactional emails, OTPs, and verification links." },
  sms: { label: "SMS", icon: Phone, description: "Text messages and OTP delivery." },
  whatsapp: { label: "WhatsApp", icon: MessageSquare, description: "WhatsApp messages and templates." },
  push: { label: "Push (FCM)", icon: Smartphone, description: "Mobile/web push notifications." },
};

function newProfile(channel: Channel, provider: string): NotifyProfile {
  return { id: "", scope: "global", tenant_id: null, channel, provider, name: `${provider} ${channel}`, config: {}, enabled: true, is_default: false };
}

export default function NexxnotifyManagementPage() {
  const platformSlug = usePlatformSlug();
  const status = useNexxnotifyStatus();
  const cfgQuery = useNexxnotifyConfig({ scope: "global" });
  const [draft, setDraft] = useState<NotifyConfigSnapshot | null>(null);
  const [saving, setSaving] = useState<string | null>(null);

  useEffect(() => { if (cfgQuery.data) setDraft(cfgQuery.data); }, [cfgQuery.data]);

  const configured = status.data?.configured ?? false;
  const available = status.data?.available ?? false;
  const checking = status.isLoading;

  const profilesByChannel = useMemo(() => {
    const map: Record<Channel, NotifyProfile[]> = { email: [], sms: [], whatsapp: [], push: [] };
    for (const p of draft?.profiles ?? []) map[p.channel]?.push(p);
    return map;
  }, [draft]);

  const catalogById = useMemo(() => Object.fromEntries((draft?.provider_catalog ?? []).map((p) => [p.id, p])), [draft]);

  const setChannelEnabled = async (channel: Channel, enabled: boolean) => {
    if (!platformSlug) return;
    setSaving(`channel:${channel}`);
    try {
      await servicesApi.putNexxnotifyChannel(platformSlug, channel, { scope: "global", enabled });
      setDraft((d) => d ? { ...d, channels: d.channels.map((c) => c.channel === channel ? { ...c, enabled } : c) } : d);
      toast.success(`${CHANNEL_META[channel].label} ${enabled ? "enabled" : "disabled"}`);
    } catch (e: any) { toast.error(e?.message ?? "Failed to update channel"); }
    finally { setSaving(null); }
  };

  const updateProfile = (idOrIdx: string, updater: (p: NotifyProfile) => NotifyProfile) => {
    setDraft((d) => d ? { ...d, profiles: d.profiles.map((p, i) => ((p.id || `new-${i}`) === idOrIdx ? updater(p) : p)) } : d);
  };

  const addProfile = (channel: Channel) => {
    const options = (draft?.provider_catalog ?? []).filter((p) => p.channels.includes(channel));
    const provider = options[0]?.id ?? "smtp";
    setDraft((d) => d ? { ...d, profiles: [...d.profiles, newProfile(channel, provider)] } : d);
  };

  const saveProfile = async (p: NotifyProfile, idx: number) => {
    if (!platformSlug) return;
    setSaving(`profile:${p.id || idx}`);
    try {
      const res = await servicesApi.upsertNexxnotifyProfile(platformSlug, { ...p, scope: "global", tenant_id: null });
      setDraft((d) => d ? { ...d, profiles: d.profiles.map((x, i) => (i === idx ? { ...x, id: res.id } : x)) } : d);
      toast.success("Provider config saved");
      cfgQuery.refetch();
    } catch (e: any) { toast.error(e?.message ?? "Failed to save provider config"); }
    finally { setSaving(null); }
  };

  const removeProfile = async (p: NotifyProfile, idx: number) => {
    if (!platformSlug) return;
    if (!p.id) { setDraft((d) => d ? { ...d, profiles: d.profiles.filter((_, i) => i !== idx) } : d); return; }
    setSaving(`delete:${p.id}`);
    try {
      await servicesApi.deleteNexxnotifyProfile(platformSlug, p.id, { scope: "global" });
      setDraft((d) => d ? { ...d, profiles: d.profiles.filter((x) => x.id !== p.id) } : d);
      toast.success("Provider config removed");
    } catch (e: any) { toast.error(e?.message ?? "Failed to remove"); }
    finally { setSaving(null); }
  };

  const testSend = async (channel: Channel) => {
    if (!platformSlug) return;
    const to = window.prompt(`Enter ${channel} test destination (email/phone/token):`);
    if (!to) return;
    setSaving(`test:${channel}`);
    try {
      const base = (await import("@/lib/endpoints")).endpoints.services(platformSlug).nexxnotifyAdminProfiles.replace(/\/profiles$/, "/test-send");
      const { post } = await import("@/lib/api-client");
      const res = await post<{ status: string; error?: string }>(base, { channel, to, body: `Nexxnotify ${channel} test`, subject: "Nexxnotify test" }, "platform");
      if (res.status === "sent") toast.success(`${channel} test sent`);
      else toast.error(res.error || `Test failed (${res.status})`);
    } catch (e: any) { toast.error(e?.message ?? "Test failed"); }
    finally { setSaving(null); }
  };

  return (
    <div className="space-y-6">
      <FadeIn>
        <div className="flex items-start justify-between gap-4">
          <div className="space-y-1">
            <div className="flex items-center gap-2 text-sm text-muted-foreground">
              <Link href="/console/services" className="inline-flex items-center gap-1 hover:text-foreground"><ChevronLeft className="h-4 w-4" />Services</Link>
            </div>
            <div className="flex items-center gap-3">
              <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-amber-500/10 text-amber-600 dark:text-amber-400"><Bell className="h-5 w-5" /></div>
              <div>
                <h1 className="text-2xl font-semibold tracking-tight">Nexxnotify</h1>
                <p className="text-sm text-muted-foreground">Global notification channels and provider configs (managed via Nexxauth).</p>
              </div>
            </div>
          </div>
          <div className="flex items-center gap-2">
            {checking ? <Badge variant="secondary" className="gap-1"><Loader2 className="h-3 w-3 animate-spin" />Checking service</Badge>
              : available ? <Badge className="gap-1 bg-emerald-600 hover:bg-emerald-600"><CheckCircle2 className="h-3 w-3" />Service available</Badge>
              : <Badge variant="destructive" className="gap-1"><XCircle className="h-3 w-3" />Service unavailable</Badge>}
          </div>
        </div>
      </FadeIn>

      {checking ? (
        <Card><CardContent className="flex items-center gap-3 p-6 text-sm text-muted-foreground"><Loader2 className="h-4 w-4 animate-spin" /> Checking Nexxnotify service status...</CardContent></Card>
      ) : !configured || !available ? (
        <Card className="border-destructive/30"><CardContent className="flex items-start gap-3 p-6">
          <XCircle className="mt-0.5 h-5 w-5 text-destructive" />
          <div className="space-y-1">
            <p className="text-sm font-medium">{!configured ? "Nexxnotify is not configured" : "Nexxnotify service is unavailable"}</p>
            <p className="text-sm text-muted-foreground">
              {!configured
                ? "Configure Nexxauth backend env (NEXXNOTIFY_URL, NEXXNOTIFY_API_KEY, NEXXNOTIFY_PRIVATE_KEY) to connect Nexxauth to Nexxnotify. No other env is needed in Nexxauth."
                : "Nexxauth cannot reach Nexxnotify. Notification features are blocked until the service is healthy."}
            </p>
            <Button variant="outline" size="sm" className="mt-2" onClick={() => status.refetch()} disabled={status.isFetching}>{status.isFetching ? <Loader2 className="mr-2 h-4 w-4 animate-spin" /> : null}Retry check</Button>
          </div>
        </CardContent></Card>
      ) : cfgQuery.isLoading || !draft ? (
        <Card><CardContent className="flex items-center gap-3 p-6 text-sm text-muted-foreground"><Loader2 className="h-4 w-4 animate-spin" /> Loading Nexxnotify config...</CardContent></Card>
      ) : (
        <>
          <Card>
            <CardHeader><CardTitle className="text-base">Channel availability</CardTitle><CardDescription>Enable/disable channels globally. Provider credentials are stored in Nexxnotify DB and managed here (UI → Nexxauth → Nexxnotify).</CardDescription></CardHeader>
            <CardContent className="grid gap-3 md:grid-cols-2">
              {(Object.keys(CHANNEL_META) as Channel[]).map((ch) => {
                const meta = CHANNEL_META[ch]; const Icon = meta.icon;
                const enabled = draft.channels.find((c) => c.channel === ch)?.enabled ?? (ch === "email");
                return (
                  <div key={ch} className="flex items-start justify-between gap-4 rounded-lg border p-3">
                    <div className="flex items-start gap-3">
                      <div className="mt-0.5 flex h-9 w-9 items-center justify-center rounded-lg bg-muted text-muted-foreground"><Icon className="h-4 w-4" /></div>
                      <div><p className="text-sm font-medium">{meta.label}</p><p className="text-xs text-muted-foreground">{meta.description}</p></div>
                    </div>
                    <div className="flex items-center gap-2">
                      <Button variant="ghost" size="sm" onClick={() => testSend(ch)} disabled={saving === `test:${ch}` || !enabled}>{saving === `test:${ch}` ? <Loader2 className="h-4 w-4 animate-spin" /> : "Test"}</Button>
                      <Switch checked={enabled} onCheckedChange={(v) => setChannelEnabled(ch, v)} disabled={saving === `channel:${ch}`} />
                    </div>
                  </div>
                );
              })}
            </CardContent>
          </Card>

          {(Object.keys(CHANNEL_META) as Channel[]).map((ch) => {
            const meta = CHANNEL_META[ch]; const Icon = meta.icon;
            const options = (draft.provider_catalog ?? []).filter((p) => p.channels.includes(ch));
            const profiles = profilesByChannel[ch];
            return (
              <Card key={ch}>
                <CardHeader className="flex-row items-start justify-between space-y-0">
                  <div>
                    <CardTitle className="text-base flex items-center gap-2"><Icon className="h-4 w-4" />{meta.label} provider configs</CardTitle>
                    <CardDescription>Set one or more provider configs for {meta.label.toLowerCase()} and mark a default. Tenants can use their own if allowed.</CardDescription>
                  </div>
                  <Button variant="outline" size="sm" onClick={() => addProfile(ch)}><Plus className="mr-2 h-4 w-4" />Add config</Button>
                </CardHeader>
                <CardContent className="space-y-4">
                  {profiles.length === 0 ? <p className="text-sm text-muted-foreground">No {meta.label.toLowerCase()} provider config yet. Global env/defaults will be used if configured.</p> : null}
                  {profiles.map((p, idx) => {
                    const realIdx = draft.profiles.indexOf(p);
                    const key = p.id || `new-${realIdx}`;
                    const catalog = catalogById[p.provider];
                    return (
                      <div key={key} className="rounded-lg border p-4 space-y-3">
                        <div className="grid gap-3 md:grid-cols-4">
                          <div className="space-y-1">
                            <Label>Name</Label>
                            <Input value={p.name} onChange={(e) => updateProfile(key, (x) => ({ ...x, name: e.target.value }))} />
                          </div>
                          <div className="space-y-1">
                            <Label>Provider</Label>
                            <select className="flex h-9 w-full rounded-md border border-input bg-transparent px-3 py-1 text-sm" value={p.provider} onChange={(e) => updateProfile(key, (x) => ({ ...x, provider: e.target.value, config: {} }))}>
                              {options.map((o) => <option key={o.id} value={o.id}>{o.name}</option>)}
                            </select>
                          </div>
                          <div className="flex items-end gap-4">
                            <label className="flex items-center gap-2 text-sm"><Switch checked={p.enabled} onCheckedChange={(v) => updateProfile(key, (x) => ({ ...x, enabled: v }))} />Enabled</label>
                            <label className="flex items-center gap-2 text-sm"><Switch checked={p.is_default} onCheckedChange={(v) => updateProfile(key, (x) => ({ ...x, is_default: v }))} />Default</label>
                          </div>
                          <div className="flex items-end justify-end gap-2">
                            <Button variant="outline" size="sm" onClick={() => saveProfile(p, realIdx)} disabled={saving === `profile:${p.id || realIdx}`}>{saving === `profile:${p.id || realIdx}` ? <Loader2 className="mr-2 h-4 w-4 animate-spin" /> : <Save className="mr-2 h-4 w-4" />}Save</Button>
                            <Button variant="ghost" size="sm" onClick={() => removeProfile(p, realIdx)} disabled={saving === `delete:${p.id}`}><Trash2 className="h-4 w-4 text-destructive" /></Button>
                          </div>
                        </div>
                        <div className="grid gap-3 md:grid-cols-2">
                          {(catalog?.fields ?? []).map((field) => (
                            <div key={field} className="space-y-1">
                              <Label>{field}</Label>
                              <Input
                                type={/password|secret|token|key|credentials/.test(field) ? "password" : "text"}
                                value={p.config?.[field] ?? ""}
                                placeholder={/password|secret|token|key|credentials/.test(field) ? "Leave unchanged to keep existing secret" : ""}
                                onChange={(e) => updateProfile(key, (x) => ({ ...x, config: { ...(x.config ?? {}), [field]: e.target.value } }))}
                              />
                            </div>
                          ))}
                        </div>
                      </div>
                    );
                  })}
                </CardContent>
              </Card>
            );
          })}
        </>
      )}
    </div>
  );
}
