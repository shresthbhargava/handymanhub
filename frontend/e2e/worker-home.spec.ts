import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { expect, test, type Page } from "@playwright/test";
import en from "../src/i18n/messages/en.json" with { type: "json" };
// Hindi is the default, so these are the strings a first visit shows.
import hi from "../src/i18n/messages/hi.json" with { type: "json" };
import { assess, seedPilot, submitEvidence } from "./fixtures";

const PHOTO = fileURLToPath(new URL("./assets/small-1.jpg", import.meta.url));

let pilot: Awaited<ReturnType<typeof seedPilot>>;

test.beforeEach(async () => {
  pilot = await seedPilot();
});

async function logIn(page: Page) {
  await page.goto("/login/");
  await page.getByLabel(hi.login.phone).fill(pilot.worker.phone);
  await page.getByLabel(hi.login.pin, { exact: true }).fill(pilot.worker.pin);
  await page.getByRole("button", { name: hi.login.submit }).click();
  await expect(page).toHaveURL("/worker/");
}

const greeting = (page: Page, messages = hi) =>
  page.getByRole("heading", { level: 1, name: messages.home.greeting.replace("{name}", pilot.worker.name) });
const card = (page: Page, messages = hi) => page.getByRole("region", { name: messages.score.cardTitle });
const work = (page: Page) => page.getByRole("region", { name: hi.home.worker });
const sending = (page: Page) => page.getByRole("region", { name: hi.outbox.title });

/** Every button and link on the page is big enough to tap. */
async function expectBigTapTargets(page: Page) {
  for (const target of await page.locator("button, a").all()) {
    const box = (await target.boundingBox())!;
    expect(Math.min(box.width, box.height), await target.innerText()).toBeGreaterThanOrEqual(48);
  }
}

test("freshWorkerSeesNotEnoughEvidenceAndTheExperimentalLabel", async ({ page }) => {
  await logIn(page);

  await expect(greeting(page)).toBeVisible();
  await expect(card(page).getByText(hi.score.notEnough)).toBeVisible();
  await expect(card(page).getByText(hi.score.experimental)).toBeVisible();
  await expect(card(page)).not.toContainText(/\d/);
  await expect(page.getByRole("link", { name: hi.capture.title })).toBeVisible();
  await expect(work(page).getByText(hi.results.empty)).toBeVisible();
  await expectBigTapTargets(page);
});

test("afterTwoApprovalsTheItemShowsTheMeanRating", async ({ page }) => {
  const id = await submitEvidence(pilot, readFileSync(PHOTO));
  await assess(pilot.mentors[0], id, { decision: "APPROVED", rating: 3 });
  await assess(pilot.mentors[1], id, { decision: "APPROVED", rating: 5 });

  await logIn(page);

  const row = work(page).getByRole("listitem");
  await expect(row).toHaveCount(1);
  await expect(row).toContainText(pilot.task.nameHi);
  await expect(row).toContainText(hi.results.approved.replace("{rating}", "4"));
  await expect(row).toContainText("4/5");
  // In the row, so that it is on screen with the rating however long the list is.
  await expect(row.getByText(hi.score.experimental)).toBeVisible();
  // One item of the three needed: a third of the bar, and still no level.
  await expect(card(page).getByRole("heading", { name: pilot.trade.nameHi })).toBeVisible();
  await expect(card(page).getByText(hi.score.notEnough)).toBeVisible();
  const strength = card(page).getByRole("progressbar", { name: hi.score.strength });
  expect(Number(await strength.getAttribute("value"))).toBeCloseTo(1 / 3);
  await expect(card(page).getByText(hi.score.experimental)).toBeVisible();
});

test("needsMoreShowsTheMentorComment", async ({ page }) => {
  const comment = "तार का जोड़ पास से दिखाएँ";
  const id = await submitEvidence(pilot, readFileSync(PHOTO));
  await assess(pilot.mentors[0], id, { decision: "NEEDS_MORE", comment });
  await assess(pilot.mentors[1], id, { decision: "APPROVED", rating: 4 });

  await logIn(page);

  const row = work(page).getByRole("listitem");
  await expect(row).toContainText(hi.results.needsMore);
  await expect(row).toContainText(comment);
  // One approval is not an outcome to put a number on.
  await expect(row).not.toContainText("/5");
});

test("logoutWarnsAboutUnsentItems", async ({ page, context }) => {
  await logIn(page);
  await page.getByRole("link", { name: hi.capture.title }).click();
  await page.getByRole("button", { name: pilot.task.nameHi }).click();
  await page.getByLabel(hi.capture.addPhoto).setInputFiles(PHOTO);
  await expect(page.getByRole("img")).toHaveCount(1);

  await context.setOffline(true);
  await page.getByRole("button", { name: hi.capture.save }).click();
  await expect(page).toHaveURL("/worker/");
  await expect(sending(page).getByText(hi.outbox.pending.replace("{count}", "1"))).toBeVisible();

  const warnings: string[] = [];
  page.once("dialog", (dialog) => {
    warnings.push(dialog.message());
    void dialog.dismiss();
  });
  await page.getByRole("button", { name: hi.common.logout }).click();
  await expect.poll(() => warnings).toEqual([hi.outbox.unsentWarning]);
  await expect(page).toHaveURL("/worker/");
  await expect(sending(page).getByText(hi.outbox.pending.replace("{count}", "1"))).toBeVisible();

  // Back on the network it is sent at once, not at the end of its backoff.
  await context.setOffline(false);
  await expect(sending(page).getByText(hi.outbox.allSent)).toBeVisible({ timeout: 8_000 });
  await expect(work(page).getByRole("listitem")).toContainText(hi.results.waiting);
});

test("languageToggleSwitchesToEnglishAndPersists", async ({ page }) => {
  await logIn(page);
  await expect(greeting(page)).toBeVisible();

  await page.getByRole("button", { name: hi.common.switchLanguage }).click();
  await expect(greeting(page, en)).toBeVisible();
  await expect(card(page, en).getByText(en.score.experimental)).toBeVisible();

  // The profile still says Hindi; the worker's own choice wins.
  const profile = page.waitForResponse((r) => r.url().endsWith("/api/v1/me/profile"));
  await page.reload();
  await profile;
  await expect(greeting(page, en)).toBeVisible();
  await expect(card(page, en).getByText(en.score.notEnough)).toBeVisible();
});
