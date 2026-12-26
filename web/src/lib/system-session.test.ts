import { describe, expect, it } from "vitest";
import { NextRequest } from "next/server";
import { isSameOrigin } from "@/lib/system-session";
import { systemSetupSchema } from "@/lib/validation";

function request(headers: Record<string, string>) {
  return new NextRequest("http://console.example/system/api/platforms", { method: "PUT", headers });
}

describe("isSameOrigin", () => {
  it("accepts a write from the console's own origin", () => {
    expect(isSameOrigin(request({ origin: "http://console.example", host: "console.example" }))).toBe(true);
  });

  it("uses the forwarded host behind a proxy", () => {
    expect(isSameOrigin(request({
      origin: "https://console.example", host: "10.0.0.5:3000", "x-forwarded-host": "console.example",
    }))).toBe(true);
  });

  it("refuses a write from another site", () => {
    expect(isSameOrigin(request({ origin: "https://evil.example", host: "console.example" }))).toBe(false);
    expect(isSameOrigin(request({ origin: "not a url", host: "console.example" }))).toBe(false);
  });

  it("refuses a cross-site request that sends no origin", () => {
    expect(isSameOrigin(request({ host: "console.example", "sec-fetch-site": "cross-site" }))).toBe(false);
    expect(isSameOrigin(request({ host: "console.example", "sec-fetch-site": "same-origin" }))).toBe(true);
  });
});

describe("systemSetupSchema", () => {
  it("needs 12 to 72 characters, typed twice", () => {
    expect(systemSetupSchema.safeParse({ password: "short", confirm: "short" }).success).toBe(false);
    expect(systemSetupSchema.safeParse({ password: "long-enough-pass", confirm: "long-enough-pazz" }).success).toBe(false);
    expect(systemSetupSchema.safeParse({ password: "long-enough-pass", confirm: "long-enough-pass" }).success).toBe(true);
  });
});
