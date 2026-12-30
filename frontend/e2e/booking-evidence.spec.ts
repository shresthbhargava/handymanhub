import { randomUUID } from "node:crypto";
import { fileURLToPath } from "node:url";
import { expect, test, type Page } from "@playwright/test";
// Hindi is the default, so these are the strings a first visit shows.
import hi from "../src/i18n/messages/hi.json" with { type: "json" };
import { ADMIN, api, bookWorker, pinToken, seedPilot, type Person } from "./fixtures";

const PHOTO = fileURLToPath(new URL("./assets/small-1.jpg", import.meta.url));

async function logIn(page: Page, who: Person, home: string) {
  await page.goto("/login/");
  await page.getByLabel(hi.login.phone).fill(who.phone);
  await page.getByLabel(hi.login.pin, { exact: true }).fill(who.pin);
  await page.getByRole("button", { name: hi.login.submit }).click();
  await expect(page).toHaveURL(home);
}

test("aCompletedBookingBecomesEvidenceAMentorReviews", async ({ page, browser }) => {
  const pilot = await seedPilot();
  const customerName = `E2E Customer ${randomUUID().slice(0, 8)}`;
  const booking = await bookWorker(pilot.worker.workerListingId, customerName);
  // The admin links the booking's skill to the trade.
  const { token } = await api<{ token: string }>("POST", "/api/v1/auth/login", ADMIN);
  const { skillId, skillName } = await api<{ skillId: number; skillName: string }>(
    "GET",
    `/api/v1/bookings/${booking.id}`,
    undefined,
    token,
  );
  await api("PATCH", `/api/v1/skills/${skillId}`, { tradeId: pilot.trade.id }, token);
  // The worker accepts, starts and completes it.
  const workerToken = await pinToken(pilot.worker);
  for (const next of ["CONFIRMED", "IN_PROGRESS", "COMPLETED"]) {
    await api("POST", `/api/v1/me/bookings/${booking.id}/status`, { next }, workerToken);
  }

  await logIn(page, pilot.worker, "/worker/");
  await page.getByRole("link", { name: hi.jobPhotos.title }).click();
  await expect(page).toHaveURL("/worker/photos/");
  await page.getByRole("button", { name: skillName }).click();
  await page.getByRole("button", { name: pilot.task.nameHi }).click();
  await page.getByRole("checkbox", { name: hi.jobPhotos.agreed }).check();
  await page.getByLabel(hi.capture.addPhoto).setInputFiles(PHOTO);
  await expect(page.getByRole("img", { name: hi.capture.photoAlt.replace("{number}", "1") })).toBeVisible();
  await page.getByRole("button", { name: hi.capture.save }).click();
  await expect(page).toHaveURL("/worker/");
  await expect(page.getByText(hi.outbox.allSent)).toBeVisible();

  // Once per booking: it is offered no more.
  await page.getByRole("link", { name: hi.jobPhotos.title }).click();
  await expect(page.getByText(hi.jobPhotos.empty)).toBeVisible();

  const context = await browser.newContext();
  const mentor = await context.newPage();
  await logIn(mentor, pilot.mentors[0], "/mentor/");
  await expect(mentor.getByText(pilot.task.nameHi)).toBeVisible();
  await context.close();
});
