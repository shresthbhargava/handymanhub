import { randomBytes, randomInt } from "node:crypto";
import { fileURLToPath } from "node:url";
import { expect, test, type Page } from "@playwright/test";
import type { MyEvidenceDto, QueueItemDto } from "../src/lib/api/types";
// Hindi is the default, so these are the strings a first visit shows.
import hi from "../src/i18n/messages/hi.json" with { type: "json" };
import { ADMIN, api, pinToken, type Person } from "./fixtures";

// The whole pilot, as its people would use it: everything through the app's
// screens except the trade itself, which the coordinator sets up beforehand.

const PHOTO = fileURLToPath(new URL("./assets/small-1.jpg", import.meta.url));

const t = hi.admin;
const digits = (count: number) => Array.from({ length: count }, () => randomInt(10)).join("");
const person = (role: string): Person => ({
  name: `E2E ${role} ${randomBytes(3).toString("hex")}`,
  phone: `${randomInt(6, 10)}${digits(9)}`,
  pin: digits(6),
});
const fill = (text: string, value: string) => text.replace(/\{\w+\}/, value);

/** A new trade with one task and a two-item checklist. Not through the UI. */
async function seedTrade() {
  const { token } = await api<{ token: string }>("POST", "/api/v1/auth/login", ADMIN);
  const suffix = randomBytes(4).toString("hex").toUpperCase();
  const trade = await api<{ id: number; code: string; nameHi: string }>(
    "POST",
    "/api/v1/admin/trades",
    { code: `E2E_${suffix}`, nameEn: `House wiring ${suffix}`, nameHi: `घरेलू वायरिंग ${suffix}` },
    token,
  );
  const nameHi = `दीवार सॉकेट लगाना ${suffix}`;
  const task = await api<{ id: number }>(
    "POST",
    `/api/v1/admin/trades/${trade.code}/tasks`,
    {
      code: `E2E_TASK_${suffix}`,
      nameEn: "Install a wall socket",
      nameHi,
      difficulty: 3,
      safetyCritical: false,
      rubricJson: JSON.stringify([
        { id: "r1", textEn: "Correct polarity", textHi: "सही ध्रुवता" },
        { id: "r2", textEn: "Neat finish", textHi: "साफ़ फिनिश" },
      ]),
    },
    token,
  );
  return { trade, task: { ...task, nameHi } };
}

const button = (page: Page, name: string) => page.getByRole("button", { name, exact: true });
const field = (page: Page, name: string) => page.getByLabel(name, { exact: true });

async function logInAsAdmin(page: Page) {
  await page.goto("/login/");
  // Admins log in from the staff login, with email.
  await page.getByRole("link", { name: hi.login.staff }).click();
  await field(page, hi.login.email).fill(ADMIN.email);
  await page.getByLabel(hi.login.password).fill(ADMIN.password);
  await button(page, hi.login.submit).click();
  await expect(page).toHaveURL("/admin/");
}

async function logIn(page: Page, who: Person, home: string) {
  await page.goto("/login/");
  await field(page, hi.login.phone).fill(who.phone);
  await field(page, hi.login.pin).fill(who.pin);
  await button(page, hi.login.submit).click();
  await expect(page).toHaveURL(home);
}

async function logOut(page: Page) {
  await button(page, hi.common.logout).click();
  await expect(page).toHaveURL("/login/");
}

/** Waits until the app shell is on the phone and the service worker answers for this page. */
async function appSaved(page: Page) {
  await expect
    .poll(
      () =>
        page.evaluate(async () => {
          const registration = await navigator.serviceWorker.getRegistration();
          return {
            active: registration?.active?.state ?? null,
            controlled: navigator.serviceWorker.controller !== null,
          };
        }),
      { timeout: 20_000 },
    )
    .toMatchObject({ active: "activated", controlled: true });
}

test("onboardCaptureAssessScoreThroughTheUi", async ({ page, context }) => {
  const { trade, task } = await seedTrade();
  const mentors = [person("Mentor"), person("Mentor")];
  const worker = person("Worker");

  // 1. The coordinator onboards two mentors of the trade, then the worker.
  await logInAsAdmin(page);
  await page.getByRole("link", { name: t.onboard }).click();
  await expect(page).toHaveURL("/admin/onboard/");
  await page.getByRole("tab", { name: t.tabs.mentor }).click();
  for (const mentor of mentors) {
    await field(page, t.name).fill(mentor.name);
    await field(page, t.phone).fill(mentor.phone);
    await field(page, t.pin).fill(mentor.pin);
    await field(page, t.trade).selectOption(String(trade.id));
    await field(page, t.years).fill("8");
    await button(page, t.createMentor).click();
    await expect(page.getByText(fill(t.created, mentor.name))).toBeVisible();
  }
  await page.getByRole("tab", { name: t.tabs.worker }).click();
  await field(page, t.name).fill(worker.name);
  await field(page, t.phone).fill(worker.phone);
  await field(page, t.pin).fill(worker.pin);
  await field(page, t.dailyRate).fill("650");
  await field(page, t.district).fill("Bhopal");
  await field(page, t.trade).selectOption(String(trade.id));
  await field(page, t.supervisor).selectOption({ label: mentors[0].name });
  await page.getByRole("radio", { name: t.self }).check();
  await page.getByRole("checkbox", { name: t.agreed }).check();
  await button(page, t.createWorker).click();
  await expect(page.getByText(fill(t.created, worker.name))).toBeVisible();
  await logOut(page);

  // 2. The worker captures with no signal; the item is sent once it returns.
  await logIn(page, worker, "/worker/");
  // Visit capture once, so that the task list is saved on the phone.
  await page.goto("/worker/capture/");
  const taskTile = page.getByRole("button", { name: task.nameHi });
  await expect(taskTile).toBeVisible();
  await appSaved(page);

  await context.setOffline(true);
  await page.goto("/worker/");
  const sending = page.getByRole("region", { name: hi.outbox.title });
  await page.getByRole("link", { name: hi.capture.title }).click();
  await taskTile.click();
  await page.getByLabel(hi.capture.addPhoto).setInputFiles(PHOTO);
  await expect(page.getByRole("img")).toHaveCount(1);
  await button(page, hi.capture.save).click();
  await expect(page).toHaveURL("/worker/");
  await expect(sending.getByText(fill(hi.outbox.pending, "1"))).toBeVisible();

  const workerToken = await pinToken(worker);
  const serverEvidence = async () =>
    (await api<MyEvidenceDto[]>("GET", "/api/v1/me/evidence", undefined, workerToken)).filter(
      (e) => e.taskId === task.id,
    );
  expect(await serverEvidence()).toEqual([]);

  await context.setOffline(false);
  await expect(sending.getByText(hi.outbox.allSent)).toBeVisible({ timeout: 20_000 });
  const [evidence, ...more] = await serverEvidence();
  expect(more).toEqual([]);
  expect(evidence).toMatchObject({ status: "SUBMITTED", captureMode: "SELF" });
  await logOut(page);

  // 3. Each mentor finds it in their own queue and approves it: ratings 3 and 5.
  for (const [mentor, rating] of [
    [mentors[0], 3],
    [mentors[1], 5],
  ] as const) {
    await logIn(page, mentor, "/mentor/");
    const rows = page.getByRole("region", { name: hi.home.mentor }).getByRole("listitem");
    await expect(rows).toHaveCount(1);
    await expect(rows.getByRole("link")).toHaveAttribute("href", `/mentor/review/?id=${evidence.id}`);
    await rows.getByRole("link").click();
    await expect(page.getByRole("heading", { level: 1, name: task.nameHi })).toBeVisible();
    const photo = page.getByRole("img", { name: fill(hi.capture.photoAlt, "1") });
    await expect.poll(() => photo.evaluate((img: HTMLImageElement) => img.naturalWidth)).toBeGreaterThan(0);
    await page.getByRole("checkbox", { name: "सही ध्रुवता" }).check();
    await button(page, hi.mentor.approve).click();
    await page.getByRole("group", { name: hi.mentor.rating }).getByRole("button", { name: String(rating) }).click();
    await page.getByRole("group", { name: hi.mentor.confidence }).getByRole("button", { name: "4" }).click();
    await button(page, hi.mentor.submit).click();
    await expect(page).toHaveURL("/mentor/");
    await expect(page.getByText(hi.mentor.notices.sent)).toBeVisible();
    await expect(page.getByRole("region", { name: hi.home.mentor }).getByText(hi.mentor.queueEmpty)).toBeVisible();
    await logOut(page);
  }
  for (const mentor of mentors) {
    const queue = await api<QueueItemDto[]>("GET", "/api/v1/assessments/queue", undefined, await pinToken(mentor));
    expect(queue).toEqual([]);
  }

  // 4. The worker sees it approved at the mean rating, and still no level: one item of three.
  await logIn(page, worker, "/worker/");
  const row = page.getByRole("region", { name: hi.home.worker }).getByRole("listitem");
  await expect(row).toHaveCount(1);
  await expect(row).toContainText(task.nameHi);
  await expect(row).toContainText(fill(hi.results.approved, "4"));
  await expect(row.getByText(hi.score.experimental)).toBeVisible();
  const card = page.getByRole("region", { name: hi.score.cardTitle });
  await expect(card.getByRole("heading", { name: trade.nameHi })).toBeVisible();
  await expect(card.getByText(hi.score.notEnough)).toBeVisible();
  await expect(card.getByText(hi.score.experimental)).toBeVisible();
  await logOut(page);

  // 5. The coordinator's competency page shows the one term, labelled experimental.
  await logInAsAdmin(page);
  await page.getByRole("link", { name: t.workers }).click();
  await expect(page).toHaveURL("/admin/workers/");
  await page.getByRole("listitem").filter({ hasText: worker.name }).getByRole("link", { name: t.competency }).click();
  await expect(page).toHaveURL(/\/admin\/competency\/\?workerId=\d+$/);
  await expect(page.getByText(fill(t.forWorker, worker.name))).toBeVisible();
  const label = page.locator("main > .experimental");
  await expect(label).toContainText(hi.score.experimental);
  const table = page.getByRole("table");
  await expect(table.locator("tbody tr")).toHaveCount(1);
  const cells = table.getByRole("row").filter({ hasText: task.nameHi }).getByRole("cell");
  // Ratings 3 and 5 at confidence 4: rating 0.75, confidence 0.8, weight 3 × 1 × 0.8.
  await expect(cells.nth(1)).toContainText(hi.score.experimental);
  await expect(cells.nth(2)).toHaveText("1.00");
  await expect(cells.nth(5)).toHaveText("0.800");
  await expect(cells.nth(6)).toHaveText("2.400");
  await expect(cells.nth(7)).toHaveText("0.750");
  expect((await label.boundingBox())!.y).toBeLessThan((await table.boundingBox())!.y);
});
