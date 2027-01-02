import { randomInt, randomUUID } from "node:crypto";
import { expect, test } from "@playwright/test";
// Hindi is the default, so these are the strings a first visit shows.
import hi from "../src/i18n/messages/hi.json" with { type: "json" };
import m from "../src/i18n/messages/account/hi.json" with { type: "json" };
import { ADMIN, api, seedPilot } from "./fixtures";

// A customer saves an address, books with it, and reports a problem with the
// booking; an admin finds the report and resolves it, and the customer sees
// that. The e2e stack lists onboarded workers and has registration on
// (hire.spec.ts).

const fill = (template: string, values: Record<string, string | number>) =>
  Object.entries(values).reduce((text, [key, value]) => text.replace(`{${key}}`, String(value)), template);

/** A worker who logs in with a PIN, listed in a pincode of their own with one trade. */
async function seedWorker() {
  const { worker } = await seedPilot();
  const { token } = await api<{ token: string }>("POST", "/api/v1/auth/login", ADMIN);
  const suffix = randomUUID().slice(0, 8);
  const pincode = `${randomInt(1, 10)}${String(randomInt(100_000)).padStart(5, "0")}`;
  await api(
    "PUT",
    `/api/v1/workers/${worker.workerListingId}`,
    { name: worker.name, phone: worker.phone, pincode },
    token,
  );
  const trade = await api<{ id: number; name: string }>(
    "POST",
    "/api/v1/skills",
    { name: `E2E account ${suffix}`, category: "E2E" },
    token,
  );
  await api("POST", `/api/v1/workers/${worker.workerListingId}/skills/${trade.id}`, { experienceYears: 5 }, token);
  return { worker, trade };
}

test("aCustomerBooksWithASavedAddressReportsAProblemAndAnAdminResolvesIt", async ({ browser }) => {
  const { worker, trade } = await seedWorker();
  const suffix = randomUUID().slice(0, 8);
  const meena = { name: `E2E Meena ${suffix}`, email: `meena-${suffix}@e2e.local`, password: `Account-${suffix}` };
  const home = `${randomInt(1, 999)} Arera Colony ${suffix}, Bhopal`;
  const what = `The worker did not come on the day ${suffix}.`;

  // ── The customer signs up ───────────────────────────────────────
  const customer = await (await browser.newContext()).newPage();
  await customer.goto("/register/");
  await customer.getByLabel(hi.register.name).fill(meena.name);
  await customer.getByLabel(hi.register.email).fill(meena.email);
  await customer.getByLabel(hi.register.password).fill(meena.password);
  await customer.getByRole("button", { name: hi.register.submit }).click();
  await expect(customer).toHaveURL("/customer/home/");

  // ── Saves an address from the account ───────────────────────────
  await customer.goto("/customer/account/");
  await expect(customer.getByLabel(m.account.email)).toHaveValue(meena.email);
  await customer.getByRole("link", { name: m.account.addresses }).click();
  await expect(customer).toHaveURL("/customer/addresses/");
  await expect(customer.getByText(m.addresses.empty)).toBeVisible();
  await customer.getByRole("button", { name: m.addresses.add }).click();
  await customer.getByLabel(m.addresses.text).fill(home);
  await customer.getByLabel(m.addresses.pincode).fill("462016");
  await customer.getByRole("button", { name: m.addresses.save }).click();
  await expect(customer.getByText(m.addresses.saved)).toBeVisible();
  await expect(customer.getByText(home)).toBeVisible();

  // ── Books the worker with it ────────────────────────────────────
  await customer.goto(`/customer/book/?worker=${worker.workerListingId}&skill=${trade.id}`);
  await customer.getByLabel(m.picker.use).selectOption({ label: m.addresses.labelHome });
  await expect(customer.getByLabel(hi.customer.book.address)).toHaveValue(home);
  const today = new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Kolkata" }).format(new Date());
  await customer.getByLabel(hi.customer.book.date).fill(today);
  await customer.getByRole("button", { name: fill(hi.customer.book.submit, { name: worker.name }) }).click();
  await expect(customer.getByText(fill(hi.customer.book.done, { name: worker.name }))).toBeVisible();
  // Saved already: nothing to offer.
  await expect(customer.getByRole("button", { name: m.picker.save })).toHaveCount(0);

  // ── Reports a problem from the booking ──────────────────────────
  await customer.getByRole("link", { name: hi.customer.book.seeBookings }).click();
  const booking = customer.getByRole("listitem").filter({ hasText: worker.name });
  await expect(booking.getByText(home)).toBeVisible();
  await booking.getByRole("link", { name: m.links.report }).click();
  await expect(customer).toHaveURL(/\/customer\/help\/\?booking=\d+#report$/);
  await expect(customer.getByLabel(m.report.booking)).not.toHaveValue("");
  await customer.getByLabel(m.report.category).selectOption("NO_SHOW");
  await customer.getByLabel(m.report.description).fill(what);
  await customer.getByRole("button", { name: m.report.submit }).click();
  await expect(customer.getByText(m.report.sent)).toBeVisible();
  const mine = customer.getByRole("listitem").filter({ hasText: what });
  await expect(mine.getByText(m.report.status.OPEN)).toBeVisible();

  // ── An admin finds it among the open ones and resolves it ───────
  const admin = await (await browser.newContext()).newPage();
  await admin.goto("/login/");
  await admin.getByRole("link", { name: hi.login.staff }).click();
  await admin.getByLabel(hi.login.email, { exact: true }).fill(ADMIN.email);
  await admin.getByLabel(hi.login.password).fill(ADMIN.password);
  await admin.getByRole("button", { name: hi.login.submit }).click();
  await expect(admin).toHaveURL("/admin/");
  await admin.getByRole("link", { name: m.admin.link }).click();
  await expect(admin).toHaveURL("/admin/problems/");
  const report = admin.getByRole("listitem").filter({ hasText: what });
  await expect(report.getByText(fill(m.admin.from, { name: meena.name }), { exact: false })).toBeVisible();
  await report.getByLabel(m.admin.move).selectOption("RESOLVED");
  await expect(report.getByText(m.admin.moved)).toBeVisible();
  await admin.getByRole("button", { name: m.report.status.RESOLVED }).click();
  await expect(admin.getByRole("listitem").filter({ hasText: what })).toBeVisible();

  // ── The customer sees it resolved ───────────────────────────────
  await customer.reload();
  await expect(customer.getByRole("listitem").filter({ hasText: what }).getByText(m.report.status.RESOLVED)).toBeVisible();

  // ── Changing the saved address leaves the booking as it was ─────
  await customer.goto("/customer/addresses/");
  await customer.getByRole("button", { name: m.addresses.edit }).click();
  await customer.getByLabel(m.addresses.text).fill(`Somewhere else ${suffix}, Bhopal`);
  await customer.getByRole("button", { name: m.addresses.save }).click();
  await expect(customer.getByText(m.addresses.saved)).toBeVisible();
  await customer.goto("/customer/bookings/");
  await expect(customer.getByRole("listitem").filter({ hasText: worker.name }).getByText(home)).toBeVisible();
});
