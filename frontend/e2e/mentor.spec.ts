import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { expect, test, type Page } from "@playwright/test";
import type { MyEvidenceDto, QueueItemDto } from "../src/lib/api/types";
// Hindi is the default, so these are the strings a first visit shows.
import hi from "../src/i18n/messages/hi.json" with { type: "json" };
import { api, assess, pinToken, seedPilot, submitEvidence, type Person } from "./fixtures";

const PHOTO = fileURLToPath(new URL("./assets/small-1.jpg", import.meta.url));
const COMMENT = "तार का जोड़ पास से दिखाएँ";

// So that page.route sees every request, photos included.
test.use({ serviceWorkers: "block" });

let pilot: Awaited<ReturnType<typeof seedPilot>>;

test.beforeEach(async () => {
  pilot = await seedPilot();
});

const submit = () => submitEvidence(pilot, readFileSync(PHOTO));

async function logIn(page: Page, mentor: Person = pilot.mentors[0]) {
  await page.goto("/login/");
  await page.getByLabel(hi.login.phone).fill(mentor.phone);
  await page.getByLabel(hi.login.pin, { exact: true }).fill(mentor.pin);
  await page.getByRole("button", { name: hi.login.submit }).click();
  await expect(page).toHaveURL("/mentor/");
}

const queue = (page: Page) => page.getByRole("region", { name: hi.home.mentor });
const rows = (page: Page) => queue(page).getByRole("listitem");
const button = (page: Page, name: string) => page.getByRole("button", { name, exact: true });
const group = (page: Page, name: string) => page.getByRole("group", { name });
const score = (page: Page, name: string, value: number) =>
  group(page, name).getByRole("button", { name: String(value) });

async function openReview(page: Page) {
  await rows(page).getByRole("link").first().click();
  await expect(page.getByRole("heading", { level: 1, name: pilot.task.nameHi })).toBeVisible();
}

/** The bodies of the assessments this page sends. */
function assessmentsSent(page: Page) {
  const bodies: unknown[] = [];
  page.on("request", (request) => {
    if (request.method() === "POST" && request.url().endsWith("/assessments")) bodies.push(request.postDataJSON());
  });
  return bodies;
}

async function serverQueue(mentor: Person) {
  return api<QueueItemDto[]>("GET", "/api/v1/assessments/queue", undefined, await pinToken(mentor));
}

async function workersEvidence() {
  const all = await api<MyEvidenceDto[]>("GET", "/api/v1/me/evidence", undefined, await pinToken(pilot.worker));
  return all.filter((e) => e.taskId === pilot.task.id);
}

/** Every button and link on the page is big enough to tap, and so is every tick-box's label. */
async function expectBigTapTargets(page: Page) {
  for (const target of await page.locator("button, a, label:has(input[type=checkbox])").all()) {
    const box = (await target.boundingBox())!;
    expect(Math.min(box.width, box.height), await target.innerText()).toBeGreaterThanOrEqual(48);
  }
}

test("queueShowsTheSubmittedItemSortedByDue", async ({ page }) => {
  const first = await submit();
  const second = await submit();
  // Newest first and one past due, so that the order on screen is the app's own.
  await page.route("**/api/v1/assessments/queue", async (route) => {
    if (route.request().method() !== "GET") return route.fallback();
    const response = await route.fetch();
    const items = (await response.json()) as QueueItemDto[];
    items.reverse();
    items.find((item) => item.evidenceId === first)!.overdue = true;
    await route.fulfill({ response, json: items });
  });

  await logIn(page);

  await expect(rows(page)).toHaveCount(2);
  await expect(rows(page).nth(0).getByRole("link")).toHaveAttribute("href", `/mentor/review/?id=${first}`);
  await expect(rows(page).nth(1).getByRole("link")).toHaveAttribute("href", `/mentor/review/?id=${second}`);
  await expect(rows(page).nth(0)).toContainText(pilot.task.nameHi);
  await expect(rows(page).nth(0)).toContainText(hi.mentor.due.replace("{time}", ""));
  await expect(rows(page).nth(0).getByText(hi.mentor.overdue)).toBeVisible();
  await expect(rows(page).nth(1).getByText(hi.mentor.overdue)).toHaveCount(0);
  await expect(queue(page).getByText(hi.mentor.assisted)).toHaveCount(0);
  await expectBigTapTargets(page);
});

test("approvingSendsRatingConfidenceAndRubric", async ({ page }) => {
  const id = await submit();
  await logIn(page);
  await openReview(page);
  await page.getByRole("checkbox", { name: "सही ध्रुवता" }).check();
  await button(page, hi.mentor.approve).click();
  await score(page, hi.mentor.rating, 4).click();
  await score(page, hi.mentor.confidence, 3).click();
  await expect(score(page, hi.mentor.rating, 4)).toHaveAttribute("aria-pressed", "true");
  await expect(page.getByText(hi.score.experimental)).toBeVisible();
  await expectBigTapTargets(page);

  const sent = page.waitForRequest((r) => r.method() === "POST" && r.url().endsWith(`/evidence/${id}/assessments`));
  await button(page, hi.mentor.submit).click();
  const request = await sent;

  expect(request.postDataJSON()).toEqual({
    decision: "APPROVED",
    rating: 4,
    confidence: 3,
    rubricScores: { r1: true, r2: false },
  });
  expect((await request.response())!.status()).toBe(201);
  await expect(page).toHaveURL("/mentor/");
  await expect(page.getByText(hi.mentor.notices.sent)).toBeVisible();
  await expect(queue(page).getByText(hi.mentor.queueEmpty)).toBeVisible();
  // The item settles with the second rater. A mean of 3 means this one's 4 was stored.
  await assess(pilot.mentors[1], id, { decision: "APPROVED", rating: 2 });
  const [item] = await workersEvidence();
  expect(item.outcome).toMatchObject({ decisions: ["APPROVED", "APPROVED"], meanRating: 3 });
});

test("rejectWithoutCommentIsBlocked", async ({ page }) => {
  const id = await submit();
  const sent = assessmentsSent(page);
  await logIn(page);
  await openReview(page);
  await score(page, hi.mentor.confidence, 4).click();

  const required = page.getByRole("alert").filter({ hasText: hi.mentor.problems.commentRequired });
  for (const decision of [hi.mentor.reject, hi.mentor.needsMore]) {
    await button(page, decision).click();
    await page.getByRole("textbox").fill("   ");
    await button(page, hi.mentor.submit).click();
    await expect(required).toBeVisible();
  }
  expect(sent).toEqual([]);
  expect((await serverQueue(pilot.mentors[0])).map((q) => q.evidenceId)).toEqual([id]);

  await page.getByRole("textbox").fill(`  ${COMMENT}  `);
  await button(page, hi.mentor.submit).click();
  await expect(page).toHaveURL("/mentor/");
  expect(sent).toEqual([
    { decision: "NEEDS_MORE", confidence: 4, comment: COMMENT, rubricScores: { r1: false, r2: false } },
  ]);
});

test("ratingIsHiddenUnlessApproving", async ({ page }) => {
  await submit();
  const sent = assessmentsSent(page);
  await logIn(page);
  await openReview(page);
  const rating = group(page, hi.mentor.rating);
  await expect(rating).toHaveCount(0);

  await button(page, hi.mentor.approve).click();
  await score(page, hi.mentor.rating, 5).click();
  await button(page, hi.mentor.reject).click();
  await expect(rating).toHaveCount(0);
  await button(page, hi.mentor.needsMore).click();
  await expect(rating).toHaveCount(0);
  // Coming back, nothing is chosen for them.
  await button(page, hi.mentor.approve).click();
  await expect(rating.getByRole("button", { pressed: true })).toHaveCount(0);
  await score(page, hi.mentor.rating, 5).click();

  await button(page, hi.mentor.reject).click();
  await score(page, hi.mentor.confidence, 2).click();
  await page.getByRole("textbox").fill(COMMENT);
  await button(page, hi.mentor.submit).click();

  await expect(page).toHaveURL("/mentor/");
  expect(sent).toHaveLength(1);
  expect(sent[0]).not.toHaveProperty("rating");
});

test("expiredPhotoUrlIsRefreshed", async ({ page }) => {
  await submit();
  let photoRequests = 0;
  // Storage answers an expired URL with 403.
  await page.route("http://127.0.0.1:9000/**", (route) =>
    ++photoRequests === 1 ? route.fulfill({ status: 403 }) : route.continue(),
  );
  let queueRequests = 0;
  page.on("request", (r) => {
    if (r.method() === "GET" && r.url().endsWith("/assessments/queue")) queueRequests++;
  });
  await logIn(page);
  await expect(rows(page)).toHaveCount(1);
  const before = queueRequests;

  await openReview(page);

  const photo = page.getByRole("img", { name: hi.capture.photoAlt.replace("{number}", "1") });
  await expect.poll(() => photo.evaluate((img: HTMLImageElement) => img.naturalWidth)).toBeGreaterThan(0);
  expect(photoRequests).toBe(2);
  expect(queueRequests - before).toBe(1);

  await button(page, hi.mentor.enlarge.replace("{number}", "1")).click();
  await expect(page.getByRole("dialog").getByRole("img")).toBeVisible();
  await button(page, hi.mentor.close).click();
  await expect(page.getByRole("dialog")).toHaveCount(0);
});

test("aDecisionTheServerAlreadyHasReturnsToTheQueue", async ({ page }) => {
  const id = await submit();
  await logIn(page);
  await openReview(page);
  // Decided elsewhere, say on another phone, while this screen was open.
  await assess(pilot.mentors[0], id, { decision: "APPROVED", rating: 3 });

  await button(page, hi.mentor.approve).click();
  await score(page, hi.mentor.rating, 4).click();
  await score(page, hi.mentor.confidence, 4).click();
  await button(page, hi.mentor.submit).click();

  await expect(page).toHaveURL("/mentor/");
  await expect(page.getByText(hi.mentor.notices.alreadyAssessed)).toBeVisible();
  await expect(queue(page).getByText(hi.mentor.queueEmpty)).toBeVisible();
});

test("leavingDuringASendStillReportsAFailure", async ({ page }) => {
  await submit();
  await logIn(page);
  await openReview(page);
  let fail = () => {};
  const failed = new Promise<void>((resolve) => (fail = resolve));
  await page.route("**/assessments", async (route) => {
    if (route.request().method() !== "POST") return route.fallback();
    await failed;
    await route.abort();
  });

  await button(page, hi.mentor.approve).click();
  await score(page, hi.mentor.rating, 4).click();
  await score(page, hi.mentor.confidence, 4).click();
  await button(page, hi.mentor.submit).click();

  await expect(button(page, hi.mentor.back)).toBeDisabled();
  // The phone's own back button can't be disabled.
  await page.goBack();
  await expect(rows(page)).toHaveCount(1);
  fail();
  await expect(page.getByText(hi.mentor.notices.notSent)).toBeVisible();
  await expect(page).toHaveURL("/mentor/");
});

test("anOfflineQueueOffersARetry", async ({ page }) => {
  await submit();
  await page.route("**/api/v1/assessments/queue", (route) => route.abort());
  await logIn(page);
  await expect(queue(page).getByText(hi.mentor.queueOffline)).toBeVisible();

  await page.unroute("**/api/v1/assessments/queue");
  await button(page, hi.mentor.retry).click();
  await expect(rows(page)).toHaveCount(1);
});

// The worker list came, but not which trade the mentor is in: that is no "no tasks".
test("assistedCaptureWithoutTheMentorsProfileOffersARetry", async ({ page }) => {
  await logIn(page);
  await page.route("**/api/v1/me/profile", (route) => route.abort());
  await page.getByRole("link", { name: hi.mentor.capture }).click();

  await expect(page.getByRole("alert").filter({ hasText: hi.mentor.loadFailed })).toBeVisible();
  await expect(page.getByText(hi.capture.noTasks)).toHaveCount(0);
  await expectBigTapTargets(page);

  await page.unroute("**/api/v1/me/profile");
  await button(page, hi.mentor.retry).click();
  await expect(page.getByRole("button", { name: pilot.worker.name })).toBeVisible();
});

/** The first mentor photographs the pilot worker's task, and it is sent. */
async function assistedCapture(page: Page) {
  await logIn(page);
  await page.getByRole("link", { name: hi.mentor.capture }).click();
  // The tile names the district too.
  await page.getByRole("button", { name: pilot.worker.name }).click();
  await button(page, pilot.task.nameHi).click();
  await page.getByLabel(hi.capture.addPhoto).setInputFiles(PHOTO);
  await expect(page.getByRole("img")).toHaveCount(1);
  await expectBigTapTargets(page);
  await button(page, hi.capture.save).click();
  await expect(page).toHaveURL("/mentor/");
  const sending = page.getByRole("region", { name: hi.outbox.title });
  await expect(sending.getByText(hi.outbox.allSent)).toBeVisible({ timeout: 20_000 });
  await expect.poll(async () => (await workersEvidence()).map((e) => [e.status, e.captureMode])).toEqual([
    ["SUBMITTED", "ASSISTED"],
  ]);
  return (await workersEvidence())[0].id;
}

test("assistedCaptureShowsAsAssistedToTheOtherMentor", async ({ page }) => {
  const id = await assistedCapture(page);

  // The same phone, handed to the other mentor.
  await button(page, hi.common.logout).click();
  // Until the logout has landed the first mentor is still signed in, and /login/ sends them home.
  await expect(page).toHaveURL("/login/");
  await logIn(page, pilot.mentors[1]);

  await expect(rows(page)).toHaveCount(1);
  await expect(rows(page).getByRole("link")).toHaveAttribute("href", `/mentor/review/?id=${id}`);
  await expect(rows(page).getByText(hi.mentor.assisted)).toBeVisible();
});

test("mentorCannotSeeTheirOwnAssistedCaptureInQueue", async ({ page }) => {
  const id = await assistedCapture(page);
  expect((await serverQueue(pilot.mentors[1])).map((q) => q.evidenceId)).toEqual([id]);
  expect(await serverQueue(pilot.mentors[0])).toEqual([]);

  await page.reload();

  await expect(queue(page).getByText(hi.mentor.queueEmpty)).toBeVisible();
  await expect(rows(page)).toHaveCount(0);
});
