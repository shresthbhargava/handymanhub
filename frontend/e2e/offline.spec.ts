import { fileURLToPath } from "node:url";
import { expect, test, type Page } from "@playwright/test";
import type { MyEvidenceDto, QueueItemDto } from "../src/lib/api/types";
// Hindi is the default, so these are the strings a first visit shows.
import hi from "../src/i18n/messages/hi.json" with { type: "json" };
import { api, pinToken, seedPilot } from "./fixtures";

const PHOTO = fileURLToPath(new URL("./assets/small-1.jpg", import.meta.url));

let pilot: Awaited<ReturnType<typeof seedPilot>>;

test.beforeEach(async () => {
  pilot = await seedPilot();
});

const loginTitle = (page: Page) => page.getByRole("heading", { level: 1, name: hi.login.title });
const greeting = (page: Page) =>
  page.getByRole("heading", { level: 1, name: hi.home.greeting.replace("{name}", pilot.worker.name) });
const sending = (page: Page) => page.getByRole("region", { name: hi.outbox.title });
const onePending = (page: Page) => sending(page).getByText(hi.outbox.pending.replace("{count}", "1"));
const task = (page: Page) => page.getByRole("button", { name: pilot.task.nameHi });

async function logIn(page: Page) {
  await page.goto("/login/");
  await page.getByLabel(hi.login.phone).fill(pilot.worker.phone);
  await page.getByLabel(hi.login.pin, { exact: true }).fill(pilot.worker.pin);
  await page.getByRole("button", { name: hi.login.submit }).click();
  await expect(page).toHaveURL("/worker/");
}

/** Waits until the app shell is on the phone and the service worker answers for this page. */
async function appSaved(page: Page) {
  // The worker's state rather than a yes or no, so that a timeout says how far it got.
  await expect
    .poll(
      () =>
        page.evaluate(async () => {
          const registration = await navigator.serviceWorker.getRegistration();
          return {
            installing: registration?.installing?.state ?? null,
            waiting: registration?.waiting?.state ?? null,
            active: registration?.active?.state ?? null,
            controlled: navigator.serviceWorker.controller !== null,
          };
        }),
      { timeout: 20_000 },
    )
    .toMatchObject({ active: "activated", controlled: true });
}

async function captureOnePhoto(page: Page) {
  await page.getByRole("link", { name: hi.capture.title }).click();
  await task(page).click();
  await page.getByLabel(hi.capture.addPhoto).setInputFiles(PHOTO);
  await expect(page.getByRole("img")).toHaveCount(1);
  await page.getByRole("button", { name: hi.capture.save }).click();
  await expect(page).toHaveURL("/worker/");
}

/** What the server holds for this pilot's task. */
async function serverEvidence(workerToken: string) {
  const all = await api<MyEvidenceDto[]>("GET", "/api/v1/me/evidence", undefined, workerToken);
  return all.filter((e) => e.taskId === pilot.task.id);
}

test("offlineCaptureSyncsExactlyOnce", async ({ page, context }) => {
  await logIn(page);
  // Visit capture once, so that the task list is saved on the phone.
  await page.goto("/worker/capture/");
  await expect(task(page)).toBeVisible();
  await appSaved(page);

  await context.setOffline(true);
  await page.goto("/worker/");
  await page.reload();
  await expect(greeting(page)).toBeVisible();

  await captureOnePhoto(page);
  await expect(greeting(page)).toBeVisible();
  await expect(onePending(page)).toBeVisible();
  // The item is still there after the app is opened again with no signal.
  await page.reload();
  await expect(greeting(page)).toBeVisible();
  await expect(onePending(page)).toBeVisible();

  const workerToken = await pinToken(pilot.worker);
  expect(await serverEvidence(workerToken)).toEqual([]);

  await context.setOffline(false);
  await expect(sending(page).getByText(hi.outbox.allSent)).toBeVisible({ timeout: 20_000 });

  // Opening the app again sends nothing twice.
  await page.reload();
  await expect(sending(page).getByText(hi.outbox.allSent)).toBeVisible();
  const evidence = await serverEvidence(workerToken);
  expect(evidence.map((e) => e.status)).toEqual(["SUBMITTED"]);
  // The worker's own list has no photos; the supervising mentor's queue does.
  const mentorToken = await pinToken(pilot.mentors[0]);
  const queue = await api<QueueItemDto[]>("GET", "/api/v1/assessments/queue", undefined, mentorToken);
  expect(queue.find((q) => q.evidenceId === evidence[0].id)?.photoUrls).toHaveLength(1);
});

test("loggingOutOfflineStillShowsTheLoginScreen", async ({ page, context }) => {
  await logIn(page);
  await page.goto("/worker/capture/");
  await expect(task(page)).toBeVisible();
  await appSaved(page);
  await page.goto("/worker/");

  await context.setOffline(true);
  await captureOnePhoto(page);
  await expect(onePending(page)).toBeVisible();

  const warnings: string[] = [];
  page.once("dialog", (dialog) => {
    warnings.push(dialog.message());
    void dialog.accept();
  });
  await page.getByRole("button", { name: hi.common.logout }).click();
  await expect(page).toHaveURL("/login/");
  expect(warnings).toEqual([hi.outbox.unsentWarning]);
  await expect(loginTitle(page)).toBeVisible();
  await page.reload();
  await expect(loginTitle(page)).toBeVisible();
});

test("appShellOpensOfflineOnAColdStart", async ({ page, context }) => {
  await page.goto("/login/");
  await appSaved(page);
  await context.setOffline(true);
  await page.close();

  const cold = await context.newPage();
  await cold.goto("/login/");
  await expect(loginTitle(cold)).toBeVisible();
  await expect(cold.getByRole("button", { name: hi.login.submit })).toBeEnabled();

  // An address with no page of its own gets the saved start page, which sends a
  // visitor on to log in. (The server would answer 404: so this was offline.)
  await cold.goto("/no-such-page/");
  await expect(cold).toHaveURL("/login/");
  await expect(loginTitle(cold)).toBeVisible();
});

// A page asked for before the worker took over, which arrives after it has: the
// worker's clients.claim() at activation passes such a page by.
test("aPageThatArrivesWhileTheAppIsBeingSavedIsServedOfflineToo", async ({ page, context }) => {
  const late = await context.newPage();
  let asked!: () => void;
  const lateAsked = new Promise<void>((resolve) => (asked = resolve));
  let deliver!: () => void;
  const delivered = new Promise<void>((resolve) => (deliver = resolve));
  await late.route("**/login/", async (route) => {
    if (route.request().isNavigationRequest()) {
      asked();
      await delivered;
    }
    await route.continue();
  });
  const lateLoaded = late.goto("/login/");
  await lateAsked;

  // Meanwhile another page installs the worker, which activates and takes over.
  await page.goto("/login/");
  await appSaved(page);
  deliver();
  await lateLoaded;
  await expect(loginTitle(late)).toBeVisible();

  await appSaved(late);
  await context.setOffline(true);
  expect(await late.evaluate(async () => (await fetch("/manifest.webmanifest")).ok)).toBe(true);
});
