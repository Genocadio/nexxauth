import { describe, expect, it } from "vitest";
import type { NotifyConfigSnapshot, NotifyProfile } from "@/api/system";
import { channelFromParam, channelSummary, fieldMeta, newProfile, providerOptions } from "./notify-providers";

const smtp = { id: "smtp", name: "SMTP", channels: ["email"], fields: ["host", "port", "security", "password"] };
const twilio = { id: "twilio", name: "Twilio", channels: ["sms", "whatsapp"], fields: ["account_sid", "auth_token"] };

function profile(over: Partial<NotifyProfile>): NotifyProfile {
  return {
    id: "p1", scope: "global", channel: "email", provider: "smtp", name: "Main", config: {},
    enabled: true, is_default: false, ...over,
  };
}

function config(over: Partial<NotifyConfigSnapshot>): NotifyConfigSnapshot {
  return { channels: [], profiles: [], provider_catalog: [smtp, twilio], ...over };
}

describe("channelFromParam", () => {
  it("reads a route segment, whatever its case", () => {
    expect(channelFromParam("email")).toBe("EMAIL");
    expect(channelFromParam("SMS")).toBe("SMS");
    expect(channelFromParam("fax")).toBeNull();
  });
});

describe("channelSummary", () => {
  it("is not set up without a provider", () => {
    const s = channelSummary(config({ channels: [{ channel: "email", enabled: false, has_provider: false }] }), "EMAIL");
    expect(s.state).toBe("not-set-up");
    expect(s.sender).toBeNull();
  });

  it("sends with the enabled default, else the first enabled account", () => {
    const backup = profile({ id: "b", name: "Backup" });
    const main = profile({ id: "m", name: "Main", is_default: true });
    const off = profile({ id: "o", name: "Off", enabled: false, is_default: true });
    const on = config({ channels: [{ channel: "email", enabled: true, has_provider: true }] });
    expect(channelSummary({ ...on, profiles: [backup, main, off] }, "EMAIL").sender?.name).toBe("Main");
    expect(channelSummary({ ...on, profiles: [off, backup] }, "EMAIL").sender?.name).toBe("Backup");
    expect(channelSummary({ ...on, profiles: [backup] }, "EMAIL").state).toBe("on");
  });

  it("only lists the channel's own accounts", () => {
    const sms = profile({ id: "s", channel: "sms", provider: "twilio" });
    expect(channelSummary(config({ profiles: [profile({}), sms] }), "SMS").providers).toEqual([sms]);
  });
});

describe("providers", () => {
  it("offers the kinds that send the channel", () => {
    expect(providerOptions([smtp, twilio], "WHATSAPP").map((p) => p.id)).toEqual(["twilio"]);
  });

  it("makes the first account of a channel its default", () => {
    expect(newProfile("EMAIL", smtp, true).is_default).toBe(true);
    expect(newProfile("EMAIL", smtp, false).is_default).toBe(false);
  });

  it("labels settings and keeps stored secrets unless retyped", () => {
    expect(fieldMeta("account_sid", profile({}), "SMS").label).toBe("Account SID");
    expect(fieldMeta("api_region", profile({}), "SMS").label).toBe("Api region");
    expect(fieldMeta("password", profile({ id: "p1" }), "EMAIL")).toMatchObject({
      secret: true, placeholder: "Stored: leave empty to keep it",
    });
    expect(fieldMeta("port", profile({ config: { security: "ssl" } }), "EMAIL").placeholder).toContain("465");
  });
});
