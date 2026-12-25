import { expect, seedOrganisation, test } from "./fixtures";

test.describe("nexxpay", () => {
  test("a platform turns on MoMo, a tenant accepts it and sends a sandbox payment", async ({ authedPage, platform }) => {
    const org = await seedOrganisation(platform);

    await authedPage.goto("/console/services/nexxpay");
    await expect(authedPage.getByText("Sandbox", { exact: true })).toBeVisible();
    const momo = authedPage.locator("[data-slot=card]", { hasText: "MTN MoMo" });
    await momo.getByRole("switch").first().click();
    await expect(momo.getByText("On", { exact: true })).toBeVisible();
    // Cards are not offered by this deployment.
    const card = authedPage.locator("[data-slot=card]", { hasText: "Not offered by Nexxpay yet." });
    await expect(card.getByRole("switch").first()).toBeDisabled();

    await authedPage.goto(`/console/organisations/${org.slug}?tab=payments`);
    const tenantMomo = authedPage.locator("[data-slot=card]", { hasText: "Accept MTN MoMo" });
    await tenantMomo.getByRole("switch").click();
    await expect(tenantMomo.getByText("Ready", { exact: true })).toBeVisible();

    await authedPage.getByRole("button", { name: "Test payment" }).click();
    await authedPage.getByLabel("Payer phone").fill("+250788123456");
    await authedPage.getByRole("button", { name: "Send" }).click();

    const row = authedPage.locator("tr", { hasText: "+250788123456" });
    await expect(row).toHaveCount(1);
    await expect(row.getByText("succeeded")).toBeVisible();
    await expect(row.getByText("1,000 RWF")).toBeVisible();
  });

  test("a payment flagged for review is listed and its review closed with a note", async ({ authedPage, platform }) => {
    const org = await seedOrganisation(platform);
    // Only a provider's late answer, an hour after a payment expired, raises the flag
    // (covered by the backend's NexxpayIntegrationTest), so this stubs the two calls
    // the review panel makes.
    const flagged = {
      id: 9001, method: "MOMO", mode: "MANAGED", amount: 2500, currency: "RWF", status: "EXPIRED",
      failureCode: "EXPIRED", failureReason: "No answer from the payer", needsReview: true,
      payer: "+250788000999", reference: null, description: null, sandbox: true, requestedBy: null,
      createdAt: new Date().toISOString(), updatedAt: new Date().toISOString(), completedAt: null,
    };
    let reviewed: unknown = null;
    await authedPage.route(/\/payments\?.*needsReview=true/, (route) =>
      route.fulfill({
        json: {
          content: reviewed ? [] : [flagged],
          page: { number: 0, size: 20, totalElements: reviewed ? 0 : 1, totalPages: reviewed ? 0 : 1 },
        },
      }),
    );
    await authedPage.route(/\/payments\/9001\/review$/, async (route) => {
      reviewed = route.request().postDataJSON();
      await route.fulfill({ json: { ...flagged, needsReview: false } });
    });

    await authedPage.goto(`/console/organisations/${org.slug}?tab=payments`);
    await expect(authedPage.getByText("1 payment needs review")).toBeVisible();
    await authedPage.getByRole("button", { name: "Close review" }).click();
    await authedPage.getByRole("dialog").getByRole("button", { name: "Close review" }).click();
    await expect(authedPage.getByText("Say how it was settled", { exact: true })).toBeVisible();

    await authedPage.getByLabel("How it was settled").fill("Refunded via MoMo ref 1234");
    await authedPage.getByRole("dialog").getByRole("button", { name: "Close review" }).click();
    await expect(authedPage.getByText("Review closed")).toBeVisible();
    expect(reviewed).toEqual({ note: "Refunded via MoMo ref 1234" });
    await expect(authedPage.getByText("1 payment needs review")).toBeHidden();
  });
});
