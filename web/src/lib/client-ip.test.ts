import { describe, expect, it } from "vitest";
import { CLIENT_IP_HEADER, PROXY_SECRET_HEADER, clientIpHeaders, clientIpOf } from "./client-ip";

const env = { CLIENT_IP_HEADER: "X-Forwarded-For", NEXXAUTH_PROXY_SECRET: "s3cret" };

describe("clientIpOf", () => {
  it("trusts no header unless the operator names one", () => {
    expect(clientIpOf(new Headers({ "x-forwarded-for": "6.6.6.6" }), {})).toBeNull();
  });

  it("takes the entry the edge added: the last of a list", () => {
    expect(clientIpOf(new Headers({ "x-forwarded-for": "6.6.6.6, 203.0.113.9" }), env)).toBe("203.0.113.9");
    expect(clientIpOf(new Headers({ "x-forwarded-for": "2001:db8::1" }), env)).toBe("2001:db8::1");
  });

  it("refuses anything that is not an IP", () => {
    expect(clientIpOf(new Headers({ "x-forwarded-for": "evil.example" }), env)).toBeNull();
  });
});

describe("clientIpHeaders", () => {
  it("sends the IP with the shared secret, or nothing", () => {
    const headers = new Headers({ "x-forwarded-for": "203.0.113.9" });
    expect(clientIpHeaders(headers, env)).toEqual({ [CLIENT_IP_HEADER]: "203.0.113.9", [PROXY_SECRET_HEADER]: "s3cret" });
    expect(clientIpHeaders(headers, { CLIENT_IP_HEADER: "x-forwarded-for" })).toEqual({});
  });
});
