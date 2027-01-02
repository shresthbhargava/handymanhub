import { randomInt, randomUUID } from "node:crypto";
import { expect, test } from "@playwright/test";
// Hindi is the default, so these are the strings a first visit shows.
import hi from "../src/i18n/messages/hi.json" with { type: "json" };
import search from "../src/i18n/messages/search/hi.json" with { type: "json" };
import { ADMIN, api } from "./fixtures";

// The find-workers screen against the real backend: the server filters and
// sorts, and the empty state offers a way out. The e2e stack's marketplace is open.

const fill = (template: string, values: Record<string, string | number>) =>
  Object.entries(values).reduce((text, [key, value]) => text.replace(`{${key}}`, String(value)), template);

/** Two workers of a trade of their own in a PIN code of their own, at ₹400 and ₹900 a day, and a customer. */
async function seed() {
  const { token } = await api<{ token: string }>("POST", "/api/v1/auth/login", ADMIN);
  const suffix = randomUUID().slice(0, 8);
  const trade = await api<{ id: number; name: string }>(
    "POST",
    "/api/v1/skills",
    { name: `E2E search ${suffix}`, category: "E2E" },
    token,
  );
  const pincode = `${randomInt(1, 10)}${String(randomInt(100_000)).padStart(5, "0")}`;
  const workers: string[] = [];
  for (const [name, dailyRate] of [
    [`E2E Low ${suffix}`, 400],
    [`E2E High ${suffix}`, 900],
  ] as const) {
    const worker = await api<{ id: number }>(
      "POST",
      "/api/v1/workers",
      { name, phone: `9${String(randomInt(1_000_000_000)).padStart(9, "0")}`, pincode, dailyRate },
      token,
    );
    await api("POST", `/api/v1/workers/${worker.id}/skills/${trade.id}`, { experienceYears: 3 }, token);
    workers.push(name);
  }
  const customer = { name: `E2E Asha ${suffix}`, email: `asha-${suffix}@e2e.local`, password: `E2e-${suffix}` };
  await api("POST", "/api/v1/auth/register", customer);
  return { trade, pincode, low: workers[0], high: workers[1], customer };
}

test("customerFiltersAndSortsWorkers", async ({ page }) => {
  const { trade, pincode, low, high, customer } = await seed();
  await page.goto("/login/#customer");
  await page.getByLabel(hi.login.email).fill(customer.email);
  await page.getByLabel(hi.login.password).fill(customer.password);
  await page.getByRole("button", { name: hi.login.submit }).click();
  await expect(page).toHaveURL(/\/customer\//);

  // Straight from an address, as the services home links: the trade by name.
  await page.goto(`/customer/?trade=${encodeURIComponent(trade.name)}&pincode=${pincode}`);
  const names = page.getByRole("main").getByRole("heading", { level: 3 });
  await expect(names).toHaveText([low, high]);
  await expect(page.getByText(fill(search.results.count, { count: 2 }))).toBeVisible();
  // No one has reviewed or been checked by a mentor: it says so, and claims nothing.
  await expect(page.getByText(search.card.noRatings)).toHaveCount(2);
  await expect(page.getByText(search.card.verified)).toHaveCount(0);

  await page.getByLabel(search.form.sort).selectOption(search.form.sorts.PRICE_HIGH);
  await page.getByRole("button", { name: search.form.search }).click();
  await expect(names).toHaveText([high, low]);

  await page.getByText(search.form.filters).click();
  await page.getByLabel(search.form.maxRate).fill("500");
  await page.getByRole("button", { name: search.form.search }).click();
  await expect(names).toHaveText([low]);
  await expect(page).toHaveURL(new RegExp(`maxRate=500`));

  // Nobody is mentor-verified here: the empty state offers to remove the filters.
  await page.getByLabel(search.form.verifiedOnly).check();
  await page.getByRole("button", { name: search.form.search }).click();
  await expect(page.getByText(search.results.none)).toBeVisible();
  await page.getByRole("button", { name: search.results.clearFilters }).click();
  await expect(names).toHaveText([high, low]);
});
