import { randomInt, randomUUID } from "node:crypto";
import { expect, test, type Page } from "@playwright/test";
// Hindi is the default, so these are the strings a first visit shows.
import hi from "../src/i18n/messages/hi.json" with { type: "json" };
import home from "../src/i18n/messages/customerHome/hi.json" with { type: "json" };
import search from "../src/i18n/messages/search/hi.json" with { type: "json" };
import ratings from "../src/i18n/messages/ratings/hi.json" with { type: "json" };
import ratingsLink from "../src/i18n/messages/ratings/link/hi.json" with { type: "json" };
import { ADMIN, api, seedPilot } from "./fixtures";

// The whole hire flow, as a customer and a worker each see it. The e2e stack
// lists onboarded workers (APP_MARKETPLACE_LISTONBOARDEDWORKERS) and has
// registration on; the app is built with NEXT_PUBLIC_REGISTRATION_ENABLED
// (playwright.config.ts). Neither is on for the pilot.

const fill = (template: string, values: Record<string, string | number>) =>
  Object.entries(values).reduce((text, [key, value]) => text.replace(`{${key}}`, String(value)), template);

/** A worker who logs in with a PIN, listed in a pincode of their own with a trade and a rate of ₹650. */
async function seedWorker() {
  const pilot = await seedPilot();
  const { token } = await api<{ token: string }>("POST", "/api/v1/auth/login", ADMIN);
  const suffix = randomUUID().slice(0, 8);
  const pincode = `${randomInt(1, 10)}${String(randomInt(100_000)).padStart(5, "0")}`;
  const { worker } = pilot;
  await api(
    "PUT",
    `/api/v1/workers/${worker.workerListingId}`,
    { name: worker.name, phone: worker.phone, pincode },
    token,
  );
  // The admin sets the rate; a worker never types it.
  await api("PUT", `/api/v1/workers/${worker.workerListingId}/daily-rate`, { dailyRate: 650 }, token);
  const trade = await api<{ id: number; name: string }>(
    "POST",
    "/api/v1/skills",
    { name: `E2E hire ${suffix}`, category: "E2E" },
    token,
  );
  await api("POST", `/api/v1/workers/${worker.workerListingId}/skills/${trade.id}`, { experienceYears: 5 }, token);
  return { worker, trade, pincode };
}

async function workerLogIn(page: Page, worker: { phone: string; pin: string }) {
  await page.goto("/login/");
  await page.getByLabel(hi.login.phone).fill(worker.phone);
  await page.getByLabel(hi.login.pin, { exact: true }).fill(worker.pin);
  await page.getByRole("button", { name: hi.login.submit }).click();
  await expect(page).toHaveURL("/worker/");
}

test("aCustomerSignsUpHiresAWorkerAndTheyTalkThroughTheBooking", async ({ browser }) => {
  const { worker, trade, pincode } = await seedWorker();
  const t = hi.customer;
  const name = worker.name;
  const suffix = randomUUID().slice(0, 8);
  const meena = { name: `E2E Meena ${suffix}`, email: `meena-${suffix}@e2e.local`, password: `Hire-${suffix}` };

  // ── The customer signs up from the login's customer mode ────────
  const customer = await (await browser.newContext()).newPage();
  await customer.goto("/login/#customer");
  await customer.getByRole("link", { name: hi.login.createAccount }).click();
  await expect(customer).toHaveURL("/register/");
  await customer.getByLabel(hi.register.name).fill(meena.name);
  await customer.getByLabel(hi.register.email).fill(meena.email);
  await customer.getByLabel(hi.register.password).fill("short");
  await customer.getByRole("button", { name: hi.register.submit }).click();
  await expect(customer.getByText(hi.register.passwordShort)).toBeVisible();
  await customer.getByLabel(hi.register.password).fill(meena.password);
  await customer.getByRole("button", { name: hi.register.submit }).click();
  await expect(customer).toHaveURL("/customer/home/");

  // ── From the services home, searches their PIN code ─────────────
  await customer.getByLabel(home.search.label).fill(pincode);
  await customer.getByRole("button", { name: home.search.submit }).click();
  await expect(customer).toHaveURL(`/customer/?pincode=${pincode}`);

  // ── Finds the worker, with their rate ───────────────────────────
  // The home's PIN code is already searched and in the box; the trade narrows it.
  await expect(customer.getByLabel(search.form.where)).toHaveValue(pincode);
  await customer.getByLabel(search.form.trade).selectOption({ label: trade.name });
  await customer.getByRole("button", { name: search.form.search }).click();
  const card = customer.getByRole("listitem").filter({ has: customer.getByRole("heading", { name }) });
  await expect(card.getByText(fill(search.card.dailyRate, { rate: "₹650" }))).toBeVisible();
  await card.getByRole("link", { name: fill(search.card.see, { name }) }).click();
  await expect(customer.getByRole("heading", { level: 1, name })).toBeVisible();
  await expect(customer.getByText(fill(t.worker.dailyRate, { rate: "₹650" }))).toBeVisible();

  // ── Books two days from today, with the estimate ────────────────
  await customer.getByRole("link", { name: fill(t.worker.book, { name }) }).click();
  const today = new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Kolkata" }).format(new Date());
  await customer.getByLabel(t.book.date).fill(today);
  await customer.getByLabel(t.book.days, { exact: true }).fill("2");
  await expect(customer.getByText(fill(t.book.estimate, { total: "₹1,300" }))).toBeVisible();
  await expect(customer.getByText(t.book.cash)).toBeVisible();
  await customer.getByLabel(t.book.address).fill("7 Arera Colony, Bhopal");
  await customer.getByRole("button", { name: fill(t.book.submit, { name }) }).click();
  await expect(customer.getByText(fill(t.book.done, { name }))).toBeVisible();
  await customer.getByRole("link", { name: t.book.seeBookings }).click();

  const booking = customer.getByRole("main").getByRole("listitem").filter({ hasText: name }).first();
  await expect(booking.getByText(t.bookings.status.PENDING)).toBeVisible();
  await expect(booking.getByText("₹1,300 नकद (₹650 रोज़ × 2 दिन)")).toBeVisible();

  // ── Sends the worker a note ──────────────────────────────────────
  await booking.getByRole("button", { name: hi.messages.show }).click();
  await expect(booking.getByText(hi.messages.warning)).toBeVisible();
  await booking.getByLabel(hi.messages.label).fill("कृपया सीढ़ी लेकर आएँ");
  await booking.getByRole("button", { name: hi.messages.send }).click();
  await expect(booking.getByText("कृपया सीढ़ी लेकर आएँ")).toBeVisible();

  // ── The worker accepts and replies, then starts and completes ───
  const phone = await (await browser.newContext()).newPage();
  await workerLogIn(phone, worker);
  await phone.getByRole("link", { name: hi.bookings.title }).click();
  const job = phone.getByRole("main").getByRole("listitem").filter({ hasText: meena.name }).first();
  await expect(job.getByText(hi.bookings.status.PENDING)).toBeVisible();
  await expect(job.getByText("₹1,300 नकद (₹650 रोज़)")).toBeVisible();
  await job.getByRole("button", { name: hi.bookings.accept, exact: true }).click();
  await job.getByRole("button", { name: hi.bookings.yes, exact: true }).click();
  await expect(job.getByText(hi.bookings.status.CONFIRMED, { exact: true })).toBeVisible();

  await job.getByRole("button", { name: hi.messages.show }).click();
  await expect(job.getByText("कृपया सीढ़ी लेकर आएँ")).toBeVisible();
  await job.getByLabel(hi.messages.label).fill("जी, सुबह 9 बजे आऊँगा");
  await job.getByRole("button", { name: hi.messages.send }).click();
  await expect(job.getByText("जी, सुबह 9 बजे आऊँगा")).toBeVisible();

  // The customer sees it on Refresh, and that the worker accepted.
  await booking.getByRole("button", { name: hi.messages.refresh }).click();
  await expect(booking.getByText("जी, सुबह 9 बजे आऊँगा")).toBeVisible();
  await customer.reload();
  await expect(booking.getByText(t.bookings.status.CONFIRMED)).toBeVisible();

  for (const [action, status] of [
    [hi.bookings.start, hi.bookings.status.IN_PROGRESS],
    [hi.bookings.complete, hi.bookings.status.COMPLETED],
  ]) {
    await job.getByRole("button", { name: action, exact: true }).click();
    await job.getByRole("button", { name: hi.bookings.yes, exact: true }).click();
    await expect(job.getByText(status, { exact: true })).toBeVisible();
  }

  // ── The customer sees Done, and the thread is read-only now ─────
  await customer.reload();
  await expect(booking.getByText(t.bookings.status.COMPLETED)).toBeVisible();
  await booking.getByRole("button", { name: hi.messages.show }).click();
  await expect(booking.getByText("जी, सुबह 9 बजे आऊँगा")).toBeVisible();
  await expect(booking.getByText(hi.messages.readOnly)).toBeVisible();
  // Nowhere is the worker's phone number shown.
  await expect(customer.getByText(worker.phone)).toHaveCount(0);

  // ── The customer rates the completed job, and the rating shows on the profile ──
  const star = (part: string, count: number) =>
    booking.getByRole("button", { name: fill(ratings.form.star, { part, count }) });
  await booking.getByRole("button", { name: fill(ratings.form.open, { name }) }).click();
  await star(ratings.form.overallPart, 4).click();
  await expect(star(ratings.form.overallPart, 4)).toHaveAttribute("aria-pressed", "true");
  await star(ratings.parts.punctuality, 5).click();
  await star(ratings.parts.workQuality, 4).click();
  await star(ratings.parts.behaviour, 5).click();
  await star(ratings.parts.cleanliness, 3).click();
  await booking.getByLabel(ratings.form.comment).fill("साफ़ और समय पर काम");
  await booking.getByRole("button", { name: ratings.form.send }).click();
  await expect(booking.getByText(ratings.form.thanks)).toBeVisible();
  // Read-only once given, after a reload too.
  await customer.reload();
  await expect(booking.getByText(`${ratings.form.yours}:`)).toBeVisible();
  await expect(booking.getByRole("button", { name: fill(ratings.form.open, { name }) })).toHaveCount(0);

  await customer.goto(`/customer/worker/?id=${worker.workerListingId}`);
  const rated = customer.getByRole("region", { name: ratings.profile.customerTitle });
  await expect(rated.getByText(fill(ratings.outOf, { rating: "4.0" }))).toBeVisible();
  await expect(rated.getByText(fill(ratings.fromOne, { count: 1 }))).toBeVisible();
  await expect(rated.getByText(fill(ratings.outOf, { rating: "3.0" }))).toBeVisible();
  // Kept apart from what mentors verified.
  await expect(customer.getByRole("region", { name: ratings.profile.mentorTitle })).toBeVisible();
  const latest = customer.getByRole("region", { name: ratings.profile.latest });
  await expect(latest.getByText("साफ़ और समय पर काम")).toBeVisible();
  // The reviewer is a first name and an initial, never the full name.
  await expect(customer.getByText(meena.name)).toHaveCount(0);

  // The worker sees it on their own feedback screen.
  await phone.goto("/worker/");
  await phone.getByRole("link", { name: ratingsLink.workerHome }).click();
  await expect(phone).toHaveURL("/worker/feedback/");
  await expect(phone.getByText(ratings.feedback.note)).toBeVisible();
  await expect(phone.getByText("साफ़ और समय पर काम")).toBeVisible();
});
