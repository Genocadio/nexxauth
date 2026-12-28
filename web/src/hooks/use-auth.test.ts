import { describe, expect, it } from "vitest";
import { sessionOf } from "@/hooks/use-auth";
import type { PlatformSignInResponse } from "@/types/api";

const user = {
  id: 1,
  firstName: "Ada",
  lastName: "Lovelace",
  email: "ada@example.com",
  phone: null,
  enabled: true,
  platforms: [],
  twoFactorEnabled: false,
  authenticatorEnabled: false,
  recoveryCodesLeft: 0,
  twoStepRequired: false,
  createdAt: "2026-01-01T00:00:00Z",
};

describe("sessionOf", () => {
  it("returns the session of a signed-in answer", () => {
    const data: PlatformSignInResponse = {
      accessToken: "a",
      refreshToken: "r",
      tokenType: "Bearer",
      expiresInSeconds: 900,
      user,
      emailVerification: null,
      authenticator: null,
    };
    expect(sessionOf(data)).toEqual({
      accessToken: "a",
      refreshToken: "r",
      tokenType: "Bearer",
      expiresInSeconds: 900,
      user,
    });
  });

  it("returns null while the sign-in waits for an email code", () => {
    const data: PlatformSignInResponse = {
      accessToken: null,
      refreshToken: null,
      tokenType: null,
      expiresInSeconds: 0,
      user: null,
      emailVerification: { ticket: "t", maskedEmail: "a**@example.com", expiresInSeconds: 600, resendInSeconds: 60, reason: "VERIFY_EMAIL" },
      authenticator: null,
    };
    expect(sessionOf(data)).toBeNull();
  });
});
