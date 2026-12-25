/** The templates an organisation's codes are sent with until it writes its own. */
export function defaultTemplatesFor(orgName: string) {
  return {
    subject: `Your ${orgName} verification code`,
    body: `Your ${orgName} verification code is {{code}}. This code will expire shortly. If you did not request this, please ignore this email.`,
    html: `<div style="font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Helvetica, Arial, sans-serif; max-width: 600px; margin: 0 auto; padding: 32px 24px; background-color: #ffffff; border-radius: 8px; border: 1px solid #e2e8f0;">
  <h2 style="color: #0f172a; margin-top: 0; font-size: 20px; font-weight: 600;">${orgName} Verification</h2>
  <p style="color: #475569; font-size: 15px; line-height: 1.5; margin-bottom: 24px;">Use the verification code below to complete your sign-in or verification request:</p>
  <div style="background-color: #f1f5f9; border-radius: 6px; padding: 16px 24px; text-align: center; margin: 24px 0;">
    <span style="font-family: monospace; font-size: 32px; font-weight: 700; letter-spacing: 6px; color: #0f172a;">{{code}}</span>
  </div>
  <p style="color: #64748b; font-size: 13px; line-height: 1.5;">This code will expire in 10 minutes. If you did not make this request, you can safely ignore this email.</p>
</div>`,
    sms: `Your ${orgName} verification code is: {{code}}. Valid for 10 minutes.`,
  };
}

/** A template with its placeholders filled with sample values, for the live preview. */
export function withSampleValues(template: string, orgName: string): string {
  return template
    .replaceAll("{{code}}", "849201")
    .replaceAll("{{organisationName}}", orgName)
    .replaceAll("{{link}}", "https://auth.med.rw/verify?token=sample_token");
}
