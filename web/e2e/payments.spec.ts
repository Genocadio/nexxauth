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
});
