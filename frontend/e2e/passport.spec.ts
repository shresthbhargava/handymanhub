import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { expect, test, type Page } from "@playwright/test";
// Hindi is the default, so these are the strings a first visit shows.
import hi from "../src/i18n/messages/hi.json" with { type: "json" };
import { assess, seedPilot, submitEvidence } from "./fixtures";

const PHOTO = fileURLToPath(new URL("./assets/small-1.jpg", import.meta.url));

let pilot: Awaited<ReturnType<typeof seedPilot>>;

// One item that counts: both assigned mentors approved it.
test.beforeEach(async () => {
  pilot = await seedPilot();
  const id = await submitEvidence(pilot, readFileSync(PHOTO));
  await assess(pilot.mentors[0], id, { decision: "APPROVED", rating: 4 });
  await assess(pilot.mentors[1], id, { decision: "APPROVED", rating: 4 });
});

// Whatever the share sheet would have been given, kept for the test to read.
test.beforeEach(async ({ page }) => {
  await page.addInitScript(() => {
    Object.defineProperty(navigator, "share", {
      configurable: true,
      value: async ({ url }: { url: string }) => {
        (window as unknown as { shared: string[] }).shared.push(url);
      },
    });
    (window as unknown as { shared: string[] }).shared = [];
  });
});

async function logIn(page: Page) {
  await page.goto("/login/");
  await page.getByLabel(hi.login.phone).fill(pilot.worker.phone);
  await page.getByLabel(hi.login.pin, { exact: true }).fill(pilot.worker.pin);
  await page.getByRole("button", { name: hi.login.submit }).click();
  await expect(page).toHaveURL("/worker/");
}

const qr = (page: Page) => page.getByRole("img", { name: hi.passport.qrLabel });
const result = (page: Page, state: "current" | "not_current") =>
  page.getByRole("region", { name: hi.verify.state[state].title });

const escape = (text: string) => text.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
/** "Valid until: <some date>". */
const validUntil = new RegExp(`^${hi.passport.validUntil.split("{date}").map(escape).join(".+")}$`);

/** Waits until the service worker controls the page, so that it opens offline. */
async function appSaved(page: Page) {
  await expect
    .poll(
      () =>
        page.evaluate(async () => {
          const registration = await navigator.serviceWorker.getRegistration();
          return { active: registration?.active?.state ?? null, controlled: navigator.serviceWorker.controller !== null };
        }),
      { timeout: 20_000 },
    )
    .toMatchObject({ active: "activated", controlled: true });
}

/** The link the share button hands to the phone's share sheet. */
async function sharedLink(page: Page) {
  await page.getByRole("button", { name: hi.passport.share }).click();
  await expect.poll(() => page.evaluate(() => (window as unknown as { shared: string[] }).shared.length)).toBe(1);
  return page.evaluate(() => (window as unknown as { shared: string[] }).shared[0]);
}

test("aWorkerIssuesAPassportThatVerifiesThenMakesItNotCurrent", async ({ page }) => {
  await logIn(page);
  await page.getByRole("link", { name: hi.passport.title }).click();
  await expect(page).toHaveURL("/worker/passport/");
  await expect(page.getByText(hi.passport.about.who)).toBeVisible();
  await expect(page.getByText(hi.score.experimental)).toBeVisible();

  await page.getByRole("button", { name: hi.passport.issue }).click();
  await expect(qr(page)).toBeVisible();
  await expect(page.getByText(validUntil)).toBeVisible();

  const link = await sharedLink(page);
  // Built from NEXT_PUBLIC_VERIFY_ORIGIN, not from the page the worker is on (localhost).
  expect(new URL(link).host).toBe("127.0.0.1:3000");
  expect(link).toMatch(/^http:\/\/127\.0\.0\.1:3000\/verify\/#[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+$/);

  await page.goto(link);
  await expect(result(page, "current")).toBeVisible();
  await expect(result(page, "current").getByText(pilot.worker.name)).toBeVisible();

  await page.goto("/worker/passport/");
  await expect(qr(page)).toBeVisible();
  await page.getByRole("button", { name: hi.passport.revoke }).click();
  await page.getByRole("button", { name: hi.passport.confirm.yes }).click();
  await expect(page.getByText(hi.passport.revoked)).toBeVisible();
  await expect(qr(page)).toHaveCount(0);

  await page.goto(link);
  await expect(result(page, "not_current")).toBeVisible();
});

test("theLastPassportStillShowsOffline", async ({ page, context }) => {
  await logIn(page);
  await page.goto("/worker/passport/");
  await page.getByRole("button", { name: hi.passport.issue }).click();
  await expect(qr(page)).toBeVisible();
  await appSaved(page);

  await context.setOffline(true);
  await page.reload();

  await expect(qr(page)).toBeVisible();
  await expect(page.getByText(hi.passport.offline.kept)).toBeVisible();
  await expect(page.getByRole("button", { name: hi.passport.issueAgain })).toBeDisabled();
  await expect(page.getByRole("button", { name: hi.passport.revoke })).toBeDisabled();
});
