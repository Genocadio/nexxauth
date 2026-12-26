import { expect, seedOrganisation, test } from "./fixtures";

// The console has two levels: the platform (sidebar) and, inside an
// organisation, its services (tabs). These tests pin that hierarchy down.
test.describe("console hierarchy", () => {
  test("the breadcrumb names the organisation, service and page", async ({ authedPage, platform }) => {
    const org = await seedOrganisation(platform);
    await authedPage.goto(`/console/organisations/${org.slug}?tab=templates`);

    const crumbs = authedPage.getByRole("navigation", { name: "Breadcrumb" });
    await expect(crumbs).toContainText("Organisations");
    await expect(crumbs).toContainText(org.name);
    await expect(crumbs).toContainText("NexxNotify");
    await expect(crumbs.locator("[aria-current=page]")).toHaveText("Templates");
  });

  test("opening a service from the overview stays inside the organisation", async ({ authedPage, platform }) => {
    const org = await seedOrganisation(platform);
    await authedPage.goto(`/console/organisations/${org.slug}`);

    for (const [service, tab] of [
      ["NexxAuth", "users"],
      ["NexxNotify", "notifications"],
      ["NexxPay", "payments"],
    ] as const) {
      await expect(authedPage.getByRole("link", { name: `Open ${service}` })).toHaveAttribute(
        "href",
        `/console/organisations/${org.slug}?tab=${tab}`,
      );
    }
  });

  test("sign-in settings live under NexxAuth, not under Settings", async ({ authedPage, platform }) => {
    const org = await seedOrganisation(platform);
    await authedPage.goto(`/console/organisations/${org.slug}?tab=users`);

    const pages = authedPage.getByRole("navigation", { name: "NexxAuth pages" });
    await pages.getByRole("link", { name: "Sign-in & security" }).click();
    await expect(authedPage).toHaveURL(/tab=security/);

    await authedPage.getByRole("navigation", { name: "Organisation services" }).getByRole("link", { name: "Settings" }).click();
    const settingsPages = authedPage.getByRole("navigation", { name: "Settings pages" });
    await expect(settingsPages.getByRole("link")).toHaveText(["Webhooks", "General"]);
  });

  test("platform service pages say they are platform-wide", async ({ authedPage }) => {
    await authedPage.goto("/console/services/nexxpay");
    const crumbs = authedPage.getByRole("navigation", { name: "Breadcrumb" });
    await expect(crumbs.getByRole("link", { name: "Platform services" })).toHaveAttribute("href", "/console/services");
    await expect(crumbs.locator("[aria-current=page]")).toHaveText("NexxPay");
  });

  test("session lifetimes sit with the sessions", async ({ authedPage, platform }) => {
    const org = await seedOrganisation(platform);
    await authedPage.goto(`/console/organisations/${org.slug}?tab=sessions`);
    await expect(authedPage.getByText("Session settings")).toBeVisible();
    await authedPage.goto(`/console/organisations/${org.slug}?tab=security`);
    await expect(authedPage.getByText("Session settings")).toHaveCount(0);
  });

  test("search finds a page inside an organisation", async ({ authedPage, platform }) => {
    const org = await seedOrganisation(platform);
    await authedPage.goto("/console/overview");
    await authedPage.getByRole("button", { name: "Open command menu" }).click();
    // An organisation's name finds its pages, each labelled with its service.
    await authedPage.getByLabel("Search pages and organisations").fill(org.name);
    await authedPage.getByRole("option", { name: /^Templates/ }).click();
    await expect(authedPage).toHaveURL(new RegExp(`/console/organisations/${org.slug}\\?tab=templates`));
  });

  test("on a phone, pickers choose the service and the page", async ({ authedPage, platform }) => {
    const org = await seedOrganisation(platform);
    await authedPage.setViewportSize({ width: 390, height: 844 });
    await authedPage.goto(`/console/organisations/${org.slug}?tab=users`);

    await authedPage.getByRole("combobox", { name: "Service" }).click();
    await authedPage.getByRole("option", { name: "NexxPay" }).click();
    await expect(authedPage).toHaveURL(/tab=payments/);

    await authedPage.getByRole("combobox", { name: "Service" }).click();
    await authedPage.getByRole("option", { name: "NexxAuth" }).click();
    await authedPage.getByRole("combobox", { name: "NexxAuth page" }).click();
    await authedPage.getByRole("option", { name: "Sign-in & security" }).click();
    await expect(authedPage).toHaveURL(/tab=security/);
  });
});
