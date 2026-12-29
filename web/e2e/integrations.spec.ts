import { expect, seedOrganisation, test } from "./fixtures";

/**
 * The screens a tenant's own backend relies on: webhooks, what each client may call,
 * and its signing keys.
 */
test.describe("integrations", () => {
  test("an endpoint is added and a test event shows up with the body that was sent", async ({ authedPage, platform }) => {
    const org = await seedOrganisation(platform);
    await authedPage.goto(`/console/organisations/${org.slug}?tab=webhooks`);

    await authedPage.getByRole("button", { name: "Add endpoint" }).click();
    const form = authedPage.getByRole("dialog");
    // Only https is accepted, and the console says so before asking the server.
    const url = form.getByLabel("URL", { exact: true });
    await url.fill("http://receiver.example.invalid/hooks");
    await expect(form.getByText("Enter an https:// URL")).toBeVisible();
    await expect(form.getByRole("button", { name: "Add endpoint" })).toBeDisabled();

    // .invalid never resolves, so the event is queued and its delivery fails without leaving the machine.
    await url.fill("https://receiver.example.invalid/hooks");
    await form.getByLabel("Users", { exact: true }).check();
    await form.getByRole("button", { name: "Add endpoint" }).click();
    await expect(authedPage.getByText("Endpoint added")).toBeVisible();

    // Its name defaults to the URL's host.
    await authedPage.getByRole("button", { name: "Send a test event to receiver.example.invalid" }).click();
    await expect(authedPage.getByText("Test event queued")).toBeVisible();
    await authedPage.getByRole("button", { name: "WEBHOOK_TEST" }).click();
    const dialog = authedPage.getByRole("dialog");
    await expect(dialog.getByText("Body sent")).toBeVisible();
    await expect(dialog.locator("pre")).toContainText('"event": "WEBHOOK_TEST"');
    await expect(dialog.locator("pre")).toContainText('"version": 1');
  });

  test("a server client is given payments and its effective settings say so", async ({ authedPage, platform }) => {
    const org = await seedOrganisation(platform);
    await authedPage.goto(`/console/organisations/${org.slug}?tab=clients`);

    await authedPage.getByRole("button", { name: "New client" }).first().click();
    await authedPage.getByLabel("Name").fill("Billing backend");
    await authedPage.getByLabel("Type").click();
    await authedPage.getByRole("option", { name: "Server" }).click();

    // A server client starts with everything but payments, which move money.
    await expect(authedPage.getByRole("checkbox", { name: /Users/ })).toBeChecked();
    await expect(authedPage.getByRole("checkbox", { name: /Payments/ })).not.toBeChecked();
    await authedPage.getByRole("checkbox", { name: /Payments/ }).check();
    await authedPage.getByRole("button", { name: "Create client" }).click();
    await authedPage.getByRole("button", { name: "Done" }).click(); // the one-time token dialog

    const row = authedPage.locator("tr", { hasText: "Billing backend" });
    await expect(row.getByText("Payments", { exact: true })).toBeVisible();
    await row.getByRole("button", { name: "Effective settings for Billing backend" }).click();
    const dialog = authedPage.getByRole("dialog", { name: "Effective settings" });
    await expect(dialog.getByText("Payments", { exact: true })).toBeVisible();
    await expect(dialog.getByText("(organisation default)").first()).toBeVisible();
  });

  test("a retired key can be revoked", async ({ authedPage, platform }) => {
    const org = await seedOrganisation(platform);
    await authedPage.goto(`/console/organisations/${org.slug}?tab=keys`);

    // Two rotations leave an active key and a retired one still verifying older tokens.
    for (let i = 0; i < 2; i++) {
      await authedPage.getByRole("button", { name: "Rotate key" }).click();
      await authedPage.getByRole("dialog").getByRole("button", { name: "Rotate key" }).click();
      await expect(authedPage.getByRole("dialog")).toBeHidden();
    }
    const retiredBadges = authedPage.getByText("Retired", { exact: true });
    await expect(retiredBadges.first()).toBeVisible();
    const before = await retiredBadges.count();

    const retired = authedPage.locator("div.rounded-lg", { hasText: "Retired" }).first();
    await retired.getByRole("button", { name: "Revoke" }).click();
    await authedPage.getByRole("dialog").getByRole("button", { name: "Revoke key" }).click();
    await expect(authedPage.getByText("Signing key revoked")).toBeVisible();
    await expect(retiredBadges).toHaveCount(before - 1);
    await expect(authedPage.getByText("Active", { exact: true })).toHaveCount(1);
  });
});
