import { expect, test } from "./fixtures";
import { uniqueEmail, uniqueSlug } from "./api";

test.describe("authentication", () => {
  test("an owner signs up, creates a platform, chooses services, then sets up an organisation", async ({ page }) => {
    const slug = uniqueSlug("reg");
    const journey = page.getByRole("navigation", { name: "Platform setup" });
    await page.goto("/register");
    await expect(journey.locator("[aria-current=step]")).toHaveText(/Account/);
    await page.getByLabel("First name").fill("Ada");
    await page.getByLabel("Last name").fill("Lovelace");
    await page.getByLabel("Work email").fill(uniqueEmail("reg"));
    await page.getByLabel("Password", { exact: true }).fill("sup3r-secret");
    await page.getByRole("button", { name: "Create account" }).click();

    // An account starts with no platform: it is asked to create one.
    await expect(page).toHaveURL(/\/start/);
    await expect(journey.locator("[aria-current=step]")).toHaveText(/Platform/);
    await page.getByLabel("Platform name").fill(`Reg ${slug}`);
    await page.getByRole("button", { name: "Create platform" }).click();

    // A fresh platform first chooses the services it offers…
    await expect(page).toHaveURL(/\/console\/onboarding\//);
    await expect(page.getByRole("heading", { name: "Choose your services" })).toBeVisible();
    await expect(journey.locator("[aria-current=step]")).toHaveText(/Services/);
    await page.getByRole("button", { name: "Continue to your first organisation" }).click();

    // …then sets up its first organisation, and a reload keeps that place.
    await expect(page.getByRole("heading", { name: "Set up your organisation" })).toBeVisible();
    await page.reload();
    await expect(page.getByRole("heading", { name: "Set up your organisation" })).toBeVisible();
    await expect(journey.locator("[aria-current=step]")).toHaveText(/Organisation/);
  });

  test("an invited person signs up from the link and joins the platform", async ({ authedPage, browser, platform }) => {
    const invitee = uniqueEmail("invitee");
    await authedPage.goto("/console/users");
    await authedPage.getByRole("button", { name: "Invite member" }).first().click();
    await authedPage.getByLabel("Email", { exact: true }).fill(invitee);
    await authedPage.getByRole("button", { name: "Create invitation" }).click();
    const link = (await authedPage.locator("code").filter({ hasText: "/invite/" }).textContent()) ?? "";
    expect(link).toContain("/invite/");

    // The invitee opens the link in their own browser, with no account yet.
    const context = await browser.newContext();
    const page = await context.newPage();
    await page.goto(new URL(link).pathname);
    await expect(page.getByRole("heading", { name: `Join E2E ${platform.platformSlug}` })).toBeVisible();
    await expect(
      page.getByRole("navigation", { name: "Joining a platform" }).locator("[aria-current=step]"),
    ).toHaveText(/Invitation/);
    await page.getByRole("link", { name: "Create an account to join" }).click();

    await expect(page.getByLabel("Work email")).toHaveValue(invitee);
    await page.getByLabel("First name").fill("Grace");
    await page.getByLabel("Last name").fill("Hopper");
    await page.getByLabel("Password", { exact: true }).fill("another-secret");
    await page.getByRole("button", { name: "Create account" }).click();

    // Back on the invitation, now signed in as the invitee.
    await expect(page).toHaveURL(/\/invite\//);
    await page.getByRole("button", { name: "Join platform" }).click();

    // Nothing to create: the invitee lands on a welcome that says where to start.
    await expect(page).toHaveURL(/\/console\/welcome/);
    await expect(page.getByRole("heading", { name: `Welcome to E2E ${platform.platformSlug}` })).toBeVisible();
    await context.close();

    // The admin now sees them as a member, and the link no longer works.
    await authedPage.reload();
    await expect(authedPage.getByText(invitee)).toBeVisible();
    const used = await browser.newPage();
    await used.goto(new URL(link).pathname);
    await expect(used.getByRole("heading", { name: "Invitation unavailable" })).toBeVisible();
    await used.close();
  });

  test("rejects invalid credentials with a clear message", async ({ page }) => {
    await page.goto("/login");
    await page.getByLabel("Email").fill("nobody@nexx.test");
    await page.getByLabel("Password", { exact: true }).fill("wrong-password");
    await page.getByRole("button", { name: "Sign in" }).click();

    await expect(page.getByText("Invalid email or password")).toBeVisible();
    await expect(page).toHaveURL(/\/login/);
  });

  test("signs an existing platform user in and out", async ({ page, platform }) => {
    await page.goto("/login");
    await page.getByLabel("Email").fill(platform.email);
    await page.getByLabel("Password", { exact: true }).fill(platform.password);
    await page.getByRole("button", { name: "Sign in" }).click();

    // The console opens on the platform dashboard, first in the sidebar.
    await expect(page).toHaveURL(/\/console\/overview/);
    await expect(
      page.getByRole("navigation", { name: "Console navigation" }).getByRole("link", { name: "Dashboard" }),
    ).toHaveAttribute("aria-current", "page");

    // Sign out via the user menu — the console sends users back to /login.
    await page.getByRole("button", { name: "Account menu" }).click();
    await page.getByRole("menuitem", { name: "Sign out" }).click();

    await expect(page).toHaveURL(/\/login/);
    await expect(page.getByRole("heading", { name: /Sign in to your platform/i })).toBeVisible();
  });
});
