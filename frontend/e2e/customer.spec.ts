import { randomInt, randomUUID } from "node:crypto";
import { expect, test } from "@playwright/test";
// Hindi is the default, so these are the strings a first visit shows.
import hi from "../src/i18n/messages/hi.json" with { type: "json" };
import search from "../src/i18n/messages/search/hi.json" with { type: "json" };
import { ADMIN, api } from "./fixtures";

// The e2e stack runs without the pilot profile, so the marketplace is open there,
// and the app is built with NEXT_PUBLIC_MARKETPLACE_ENABLED=true (playwright.config.ts).

const fill = (template: string, values: Record<string, string>) =>
  Object.entries(values).reduce((text, [key, value]) => text.replace(`{${key}}`, value), template);

/** A worker on the open marketplace (no pilot profile) with a trade of their own, and a new customer. */
async function seedMarketplace() {
  const { token } = await api<{ token: string }>("POST", "/api/v1/auth/login", ADMIN);
  const suffix = randomUUID().slice(0, 8);
  const trade = await api<{ id: number; name: string }>(
    "POST",
    "/api/v1/skills",
    { name: `E2E trade ${suffix}`, category: "E2E" },
    token,
  );
  const pincode = `${randomInt(1, 10)}${String(randomInt(100_000)).padStart(5, "0")}`;
  const worker = await api<{ id: number; name: string }>(
    "POST",
    "/api/v1/workers",
    {
      name: `E2E Ravi ${suffix}`,
      phone: `9${String(randomInt(1_000_000_000)).padStart(9, "0")}`,
      pincode,
      dailyRate: 700,
    },
    token,
  );
  await api("POST", `/api/v1/workers/${worker.id}/skills/${trade.id}`, { experienceYears: 6 }, token);

  // A customer registers themselves, as anyone can.
  const customer = { name: `E2E Meena ${suffix}`, email: `meena-${suffix}@e2e.local`, password: `E2e-${suffix}` };
  await api("POST", "/api/v1/auth/register", customer);
  return { trade, pincode, worker, customer };
}

test("customerBooksAWorker", async ({ page }) => {
  const { trade, pincode, worker, customer } = await seedMarketplace();
  const t = hi.customer;
  const name = worker.name;

  // Customer mode on the login; the customer's home is the customer screens.
  await page.goto("/login/#customer");
  await page.getByLabel(hi.login.email).fill(customer.email);
  await page.getByLabel(hi.login.password).fill(customer.password);
  await page.getByRole("button", { name: hi.login.submit }).click();
  await expect(page).toHaveURL("/customer/");
  await expect(page.getByRole("heading", { level: 1, name: search.title })).toBeVisible();

  // Search by trade and pincode.
  await page.getByLabel(search.form.trade).selectOption({ label: trade.name });
  await page.getByLabel(search.form.where).fill(pincode);
  await page.getByRole("button", { name: search.form.search }).click();
  const card = page.getByRole("listitem").filter({ has: page.getByRole("heading", { name }) });
  await expect(card).toBeVisible();
  await expect(card.getByText(search.card.noRatings)).toBeVisible();
  await expect(card.getByText(fill(search.card.area, { pincode }))).toBeVisible();

  // The profile, then book from it.
  await card.getByRole("link", { name: fill(search.card.see, { name }) }).click();
  await expect(page.getByRole("heading", { level: 1, name })).toBeVisible();
  await page.getByRole("link", { name: fill(t.worker.book, { name }) }).click();
  await expect(page.getByRole("heading", { level: 1, name: fill(t.book.title, { name }) })).toBeVisible();

  // Tomorrow in India, where the server reads the date.
  const tomorrow = new Date(Date.now() + 24 * 60 * 60 * 1000);
  const date = new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Kolkata" }).format(tomorrow);
  await page.getByLabel(t.book.date).fill(date);
  await page.getByLabel(t.book.days, { exact: true }).fill("2");
  await page.getByLabel(t.book.address).fill("7 Arera Colony, Bhopal");
  await page.getByLabel(t.book.notes).fill("Two new sockets in the kitchen");
  await page.getByRole("button", { name: fill(t.book.submit, { name }) }).click();
  await expect(page.getByText(fill(t.book.done, { name }))).toBeVisible();

  // Under My bookings, waiting for the worker.
  await page.getByRole("link", { name: t.book.seeBookings }).click();
  await expect(page).toHaveURL("/customer/bookings/");
  const booking = page.getByRole("listitem").filter({ hasText: name });
  await expect(booking.getByText(t.bookings.status.PENDING)).toBeVisible();
  await expect(booking.getByText("Two new sockets in the kitchen")).toBeVisible();

  // Cancel asks first.
  await booking.getByRole("button", { name: t.bookings.cancel }).click();
  await expect(booking.getByText(fill(t.bookings.confirmCancel, { name }))).toBeVisible();
  await booking.getByRole("button", { name: t.bookings.yesCancel }).click();
  await expect(booking.getByText(t.bookings.status.CANCELLED)).toBeVisible();
  await expect(booking.getByRole("button", { name: t.bookings.cancel })).toHaveCount(0);

  // The server agrees, after a reload.
  await page.reload();
  await expect(
    page.getByRole("listitem").filter({ hasText: name }).getByText(t.bookings.status.CANCELLED),
  ).toBeVisible();
});
