"use client";

import { useDocs } from "@/components/docs/docs-provider";
import { Endpoint } from "@/components/docs/endpoint";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert";
import { Info } from "lucide-react";

export default function LoginPage() {
  const docs = useDocs();

  const loginFields = [];
  if (docs.identifiers.emailCanLogin) loginFields.push("email");
  if (docs.identifiers.usernameCanLogin) loginFields.push("username");
  if (docs.identifiers.phoneCanLogin) loginFields.push("phone");

  return (
    <div className="space-y-8">
      <div>
        <h1 className="text-3xl font-bold tracking-tight">Login</h1>
        <p className="mt-2 text-muted-foreground">
          Authenticate an existing user and receive access tokens.
        </p>
      </div>

      <Alert>
        <Info className="h-4 w-4" />
        <AlertTitle>Your Configuration</AlertTitle>
        <AlertDescription>
          <p className="mb-2">Login identifiers (use one of):</p>
          <ul className="list-disc list-inside space-y-1">
            {loginFields.length > 0 ? (
              loginFields.map((field) => (
                <li key={field} className="capitalize">{field}</li>
              ))
            ) : (
              <li>No login identifiers configured</li>
            )}
          </ul>
          {docs.customFields.some((f) => f.loginEnabled) && (
            <>
              <p className="mt-2 mb-2">Custom login fields:</p>
              <ul className="list-disc list-inside space-y-1">
                {docs.customFields
                  .filter((f) => f.loginEnabled)
                  .map((field) => (
                    <li key={field.key}>{field.key}</li>
                  ))}
              </ul>
            </>
          )}
        </AlertDescription>
      </Alert>

      <Endpoint
        method="POST"
        path="/auth/login"
        description="Login with credentials"
        auth="Public (with X-Client-Id header)"
        request={JSON.stringify(
          {
            identifier: "johndoe",
            identifierType: "USERNAME",
            password: "securePassword123",
          },
          null,
          2
        )}
        response={JSON.stringify(
          {
            ...(docs.auth.twoFactorEnabled
              ? { status: "ACTION_REQUIRED", actionToken: "eyJhbGciOiJSUzI1NiIs...", expiresInSeconds: 300 }
              : {
                  status: "AUTHENTICATED",
                  accessToken: "eyJhbGciOiJSUzI1NiIs...",
                  refreshToken: "dGhpcyBpcyBhIHJlZnJl...",
                  tokenType: "Bearer",
                  expiresInSeconds: docs.sessions.accessTokenTtlSeconds,
                }),
            user: {
              id: 1,
              firstName: "John",
              lastName: "Doe",
              username: "johndoe",
              email: "john@example.com",
              phone: null,
              enabled: true,
              emailVerified: false,
              phoneVerified: false,
              authTypes: ["PASSWORD"],
              roles: ["User"],
              createdAt: "2024-01-01T00:00:00Z",
              metadata: {},
            },
            actions: [
              ...(docs.auth.twoFactorEnabled ? ["OTP_NEEDED"] : []),
              ...(docs.auth.emailVerificationEnabled ? ["VERIFY_EMAIL"] : []),
              ...(docs.auth.phoneVerificationEnabled ? ["VERIFY_PHONE"] : []),
            ],
            steps: [
              ...(docs.auth.twoFactorEnabled
                ? [
                    {
                      action: "OTP_NEEDED",
                      level: "REQUIRED",
                      reason: "SIGN_IN_CODE",
                      target: { channel: "EMAIL", addressId: 7, masked: "j***@example.com" },
                      codeSent: true,
                      start: { method: "POST", path: `/${docs.organisation.platformSlug}/auth/login` },
                      dismissible: false,
                    },
                  ]
                : []),
              ...(docs.auth.emailVerificationEnabled
                ? [
                    {
                      action: "VERIFY_EMAIL",
                      level: docs.auth.requireEmailVerificationOnRegister ? "REQUIRED" : "RECOMMENDED",
                      reason: docs.auth.requireEmailVerificationOnRegister
                        ? "VERIFICATION_REQUIRED"
                        : "VERIFICATION_RECOMMENDED",
                      target: { channel: "EMAIL", addressId: 7, masked: "j***@example.com" },
                      codeSent: false,
                      start: { method: "POST", path: `/${docs.organisation.platformSlug}/auth/verifications/request` },
                      dismissible: !docs.auth.requireEmailVerificationOnRegister,
                    },
                  ]
                : []),
            ],
          },
          null,
          2
        )}
      />

      <Card>
        <CardHeader>
          <CardTitle>Steps: what the user should do next</CardTitle>
        </CardHeader>
        <CardContent className="space-y-3 text-sm text-muted-foreground">
          <p>
            Every sign-in, sign-up and refresh answers with <code>steps</code>, most pressing first. Each says what to
            do (<code>action</code>), how strongly (<code>level</code>), why (<code>reason</code>), which address it
            concerns (<code>target</code>) and which endpoint does it (<code>start</code>). <code>actions</code> is the
            older form: just the names.
          </p>
          <ul className="list-disc list-inside space-y-1">
            <li>
              <code>REQUIRED</code>: no session yet (<code>status</code> is <code>ACTION_REQUIRED</code>). Call the
              step&apos;s <code>start</code> endpoint with the <code>actionToken</code> as the bearer token; it answers
              with the next response, so repeat until <code>AUTHENTICATED</code>.
            </li>
            <li>
              <code>REQUIRED_SOON</code>: signed in, but it becomes required at <code>deadline</code>. Show a countdown.
            </li>
            <li>
              <code>RECOMMENDED</code>: a suggestion. Show it, and let the user hide it with{" "}
              <code>POST /organisations/{"{id}"}/users/me/steps/{"{action}"}/dismiss</code>.
            </li>
          </ul>
          <p>
            Between sign-ins, <code>GET /organisations/{"{id}"}/users/me/steps</code> gives the current list (the
            access token&apos;s <code>actions</code> claim is only as fresh as the token).
          </p>
        </CardContent>
      </Card>

      <Endpoint
        method="GET"
        path="/auth/options"
        description="What sign-in and sign-up offer for this client, so a login screen can build itself"
        auth="Public (with X-Client-Id header)"
        response={JSON.stringify(
          {
            organisationId: docs.organisation.id,
            identifiers: loginFields.map((f) => f.toUpperCase()),
            passwordLogin: true,
            codeLogin: docs.auth.otpLoginEnabled,
            codeChannels: docs.auth.otpLoginEnabled ? ["EMAIL"] : [],
            registration: true,
            emailVerification: docs.auth.requireEmailVerificationOnRegister
              ? "REQUIRED"
              : docs.auth.emailVerificationEnabled
                ? "OPTIONAL"
                : "OFF",
            phoneVerification: docs.auth.phoneVerificationEnabled ? "OPTIONAL" : "OFF",
            passwordReset: docs.auth.passwordResetEnabled,
            passwordResetChannels: docs.auth.passwordResetEnabled ? ["EMAIL"] : [],
            twoFactor: docs.auth.twoFactorEnabled,
            captchaRequired: false,
            verificationDelivery: "OTP",
          },
          null,
          2
        )}
      />

      {docs.auth.otpLoginEnabled ? (
        <Card>
          <CardHeader>
            <CardTitle>Sign in with a code</CardTitle>
          </CardHeader>
          <CardContent className="space-y-4">
            <p className="text-sm text-muted-foreground">
              Ask for a code with the identifier only. The answer carries an <code>actionToken</code>: send the
              code back <strong>with that token</strong> as the bearer, <strong>from the same IP</strong>. A code
              sent alone, with another token or from another IP is refused (<code>400</code>), and a wrong IP is
              logged. The token only finishes this sign-in; it never reaches your API.
            </p>
            <Endpoint
              method="POST"
              path="/auth/login"
              description="1. Send a code"
              auth="Public (with X-Client-Id header)"
              request={JSON.stringify({ identifier: "user@example.com", identifierType: "EMAIL", authType: "OTP" }, null, 2)}
              response={JSON.stringify({
                status: "ACTION_REQUIRED",
                actionToken: "eyJhbGciOiJIUzI1NiJ9...",
                expiresInSeconds: 600,
                actions: ["OTP_NEEDED"],
                steps: [{ action: "OTP_NEEDED", level: "REQUIRED", reason: "SIGN_IN_CODE", codeSent: true,
                  start: { method: "POST", path: `/${docs.organisation.platformSlug}/auth/login` }, dismissible: false }],
              }, null, 2)}
            />
            <Endpoint
              method="POST"
              path="/auth/login"
              description="2. Send it back with its token (Authorization: Bearer <actionToken>)"
              auth="X-Client-Id + the actionToken from step 1"
              request={JSON.stringify({ identifier: "user@example.com", identifierType: "EMAIL", authType: "OTP", otpCode: "123456" }, null, 2)}
              response={JSON.stringify({ status: "AUTHENTICATED", accessToken: "eyJhbGciOiJSUzI1NiJ9...", refreshToken: "...", tokenType: "Bearer", expiresInSeconds: 900 }, null, 2)}
            />
          </CardContent>
        </Card>
      ) : null}

      <Card>
        <CardHeader>
          <CardTitle>Identifier Types</CardTitle>
        </CardHeader>
        <CardContent>
          <p className="text-sm text-muted-foreground mb-4">
            The <code>identifierType</code> field tells the API which field you&apos;re using:
          </p>
          <div className="space-y-2">
            {docs.identifiers.usernameCanLogin && (
              <div className="flex items-center gap-2">
                <code className="text-sm">USERNAME</code>
                <span className="text-sm text-muted-foreground">— Login with username</span>
              </div>
            )}
            {docs.identifiers.emailCanLogin && (
              <div className="flex items-center gap-2">
                <code className="text-sm">EMAIL</code>
                <span className="text-sm text-muted-foreground">— Login with email</span>
              </div>
            )}
            {docs.identifiers.phoneCanLogin && (
              <div className="flex items-center gap-2">
                <code className="text-sm">PHONE</code>
                <span className="text-sm text-muted-foreground">— Login with phone number</span>
              </div>
            )}
          </div>
        </CardContent>
      </Card>
    </div>
  );
}
