import { randomUUID } from "node:crypto";
import { expect, test, type Page } from "@playwright/test";
// Hindi is the default, so these are the strings a first visit shows.
import hi from "../src/i18n/messages/hi.json" with { type: "json" };
import { bookWorker, seedPilot } from "./fixtures";

let pilot: Awaited<ReturnType<typeof seedPilot>>;
// Unique, so that the row is this test's own booking.
let customerName: string;

// The e2e stack runs without the pilot profile: there an admin may book any listing.
test.beforeEach(async () => {
  pilot = await seedPilot();
  customerName = `E2E Customer ${randomUUID().slice(0, 8)}`;
  await bookWorker(pilot.worker.workerListingId, customerName);
});

async function logIn(page: Page) {
  await page.goto("/login/");
  await page.getByLabel(hi.login.phone).fill(pilot.worker.phone);
  await page.getByLabel(hi.login.pin, { exact: true }).fill(pilot.worker.pin);
  await page.getByRole("button", { name: hi.login.submit }).click();
  await expect(page).toHaveURL("/worker/");
}

test("aWorkerAcceptsStartsAndCompletesABooking", async ({ page }) => {
  await logIn(page);
  await page.getByRole("link", { name: hi.bookings.title }).click();
  await expect(page).toHaveURL("/worker/bookings/");
  const row = page.getByRole("listitem").filter({ hasText: customerName });
  await expect(row.getByText(hi.bookings.status.PENDING)).toBeVisible();

  for (const [action, status] of [
    [hi.bookings.accept, hi.bookings.status.CONFIRMED],
    [hi.bookings.start, hi.bookings.status.IN_PROGRESS],
    [hi.bookings.complete, hi.bookings.status.COMPLETED],
  ]) {
    await row.getByRole("button", { name: action, exact: true }).click();
    await row.getByRole("button", { name: hi.bookings.yes, exact: true }).click();
    await expect(row.getByText(status, { exact: true })).toBeVisible();
  }
  await expect(row.getByRole("button")).toHaveCount(0);
});
