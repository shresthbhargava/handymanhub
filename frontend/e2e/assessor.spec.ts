import { randomInt } from "node:crypto";
import { readFileSync } from "node:fs";
import { expect, test, type Page, type Request } from "@playwright/test";
import type { PracticalTestDto } from "../src/lib/api/types";
import en from "../src/i18n/messages/en.json" with { type: "json" };
// Hindi is the default, so these are the strings a first visit shows.
import hi from "../src/i18n/messages/hi.json" with { type: "json" };
import { ADMIN, api, assess, pinToken, seedAssessor, seedPilot, submitEvidence } from "./fixtures";

const PHOTO = new URL("./assets/small-1.jpg", import.meta.url);
const ZONE = "Asia/Kolkata";

// The browser runs in India's zone, so the instant a local time means is known here.
// Service workers blocked: every request the page makes is then seen.
test.use({ serviceWorkers: "block", timezoneId: ZONE });

let pilot: Awaited<ReturnType<typeof seedPilot>>;

test.beforeEach(async () => {
  pilot = await seedPilot();
});

const t = hi.assessor;
const format = (text: string, values: Record<string, string | number>) =>
  text.replace(/\{(\w+)\}/g, (_, key: string) => String(values[key]));

/** An instant's local date in the browser's zone, as YYYY-MM-DD. */
const dateInZone = (when: Date) =>
  new Intl.DateTimeFormat("en-CA", { timeZone: ZONE, year: "numeric", month: "2-digit", day: "2-digit" }).format(when);

/** A local date `daysAgo` days back in the browser's zone. */
const dayInZone = (daysAgo: number) => dateInZone(new Date(Date.now() - daysAgo * 24 * 60 * 60 * 1000));

/** The instant an IST wall-clock time means: India has no daylight saving, so +05:30 always. */
const istInstant = (local: string) => new Date(`${local}:00+05:30`).toISOString();

/** Now, to the minute, in the browser's zone, as datetime-local wants it. */
function minuteInZone(): string {
  // One instant for the date and the time: two could straddle midnight.
  const now = new Date();
  const parts = new Intl.DateTimeFormat("en-CA", {
    timeZone: ZONE, hourCycle: "h23", hour: "2-digit", minute: "2-digit",
  }).formatToParts(now);
  const part = (type: string) => parts.find((each) => each.type === type)!.value;
  return `${dateInZone(now)}T${part("hour")}:${part("minute")}`;
}

/**
 * A time after the seeded list was frozen and before now. Tests cannot be dated
 * before the minute their list was frozen, and the list is frozen as the test starts.
 */
// The minute the list was frozen, which the minute-precise rule accepts. Tests
// put there tie with a form test in the same minute, and ties are ordered by id
// (recording order) on the server and newest first on the page, so the order is
// the same whichever minute the form test lands in.
const freezeMinute = () => {
  const at = new Date(pilot.list.frozenAt);
  at.setUTCSeconds(0, 0);
  return at.toISOString();
};

async function logIn(page: Page) {
  await page.goto("/login/");
  await page.getByLabel(hi.login.phone).fill(pilot.assessor.phone);
  await page.getByLabel(hi.login.pin, { exact: true }).fill(pilot.assessor.pin);
  await page.getByRole("button", { name: hi.login.submit }).click();
  await expect(page).toHaveURL("/assessor/");
}

const field = (page: Page, label: string) => page.getByLabel(label, { exact: true });
const submitButton = (page: Page) => page.getByRole("button", { name: t.submit, exact: true });
/** How the page names a worker: with district and id, so that namesakes differ. */
const label = (district = "Bhopal", id = pilot.worker.workerProfileId) =>
  format(t.workerOption, { name: pilot.worker.name, district, id });
const pastSection = (page: Page) => page.getByRole("region", { name: format(t.past, { name: label() }), exact: true });

async function choose(page: Page) {
  await field(page, t.worker).selectOption(String(pilot.worker.workerProfileId));
  await field(page, t.task).selectOption(String(pilot.task.id));
}

/** The practical tests this page sends. */
function testsSent(page: Page) {
  const sent: Request[] = [];
  page.on("request", (request) => {
    if (request.method() === "POST" && request.url().endsWith("/api/v1/pilot/practical-tests")) sent.push(request);
  });
  return sent;
}

/** Every request the page makes to the API, from the login on. */
function apiRequests(page: Page) {
  const seen: string[] = [];
  page.on("request", (request) => {
    const url = new URL(request.url());
    if (url.origin === "http://localhost:8081") seen.push(`${request.method()} ${url.pathname}${url.search}`);
  });
  return seen;
}

async function expectBigTapTargets(page: Page) {
  for (const target of await page.locator("button, a, select, input, textarea").all()) {
    if (!(await target.isVisible())) continue;
    const box = (await target.boundingBox())!;
    expect(Math.min(box.width, box.height), await target.evaluate((e) => e.outerHTML)).toBeGreaterThanOrEqual(48);
  }
}

/** A second worker with the same name as the pilot's, in another district. */
async function onboardNamesake() {
  const { token } = await api<{ token: string }>("POST", "/api/v1/auth/login", ADMIN);
  const consent = await api<{ version: string }>("GET", "/api/v1/consent/current?lang=hi");
  const phone = `${randomInt(6, 10)}${Array.from({ length: 9 }, () => randomInt(10)).join("")}`;
  const listing = await api<{ id: number }>(
    "POST",
    "/api/v1/workers",
    { name: pilot.worker.name, phone, dailyRate: 600 },
    token,
  );
  const created = await api<{ workerProfileId: number }>(
    "POST",
    "/api/v1/admin/workers",
    {
      name: pilot.worker.name,
      phone,
      pin: "246810",
      workerId: listing.id,
      supervisingMentorProfileId: pilot.mentors[0].mentorProfileId,
      district: "Indore",
      preferredLanguage: "hi",
      consent: { version: consent.version, language: "hi", method: "SELF" },
    },
    token,
  );
  return created.workerProfileId;
}

test("assessorRecordsATestAndSeesItListed", async ({ page }) => {
  const namesakeId = await onboardNamesake();
  // An earlier test of the same worker, already on the server.
  await api(
    "POST",
    "/api/v1/pilot/practical-tests",
    { workerProfileId: pilot.worker.workerProfileId, taskId: pilot.task.id, listId: pilot.list.id, score: 41, conductedAt: freezeMinute(), notes: "पहली जाँच" },
    await pinToken(pilot.assessor),
  );
  // Another assessor's test of the same worker and task: never shown here, or it would anchor this one.
  const otherNotes = `दूसरे जाँचकर्ता की टिप्पणी ${randomInt(1_000_000)}`;
  await api(
    "POST",
    "/api/v1/pilot/practical-tests",
    { workerProfileId: pilot.worker.workerProfileId, taskId: pilot.task.id, listId: pilot.list.id, score: 59, conductedAt: freezeMinute(), notes: otherNotes },
    await pinToken(await seedAssessor()),
  );
  // Held until released, so that the form can be seen locked and tapped again.
  let release!: () => void;
  const held = new Promise<void>((resolve) => (release = resolve));
  await page.route("**/api/v1/pilot/practical-tests", async (route) => {
    if (route.request().method() !== "POST") return route.fallback();
    await held;
    await route.fallback();
  });
  const sent = testsSent(page);
  await logIn(page);

  // Namesakes are told apart by district and id.
  const workers = field(page, t.worker);
  for (const [id, district] of [
    [pilot.worker.workerProfileId, "Bhopal"],
    [namesakeId, "Indore"],
  ] as const) {
    const option = workers.locator(`option[value="${id}"]`);
    await expect(option).toHaveText(label(district, id));
  }
  // Tasks are grouped by trade.
  await expect(
    field(page, t.task).locator(`optgroup[label="${pilot.trade.nameHi}"] option[value="${pilot.task.id}"]`),
  ).toHaveText(pilot.task.nameHi);

  // The time starts at now, to the minute, in the browser's zone.
  const when = field(page, t.conductedAt);
  const shown = await when.inputValue();
  expect(shown).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/);
  const drift = Date.now() - new Date(istInstant(shown)).getTime();
  expect(drift).toBeGreaterThanOrEqual(0);
  expect(drift).toBeLessThan(3 * 60 * 1000);

  await choose(page);
  // The worker's earlier test shows below the form.
  await expect(pastSection(page).getByRole("listitem")).toHaveCount(1);
  await expect(pastSection(page)).toContainText(format(t.pastMarks, { score: 41 }));

  const conducted = minuteInZone();
  await field(page, t.score).fill("73");
  await when.fill(conducted);
  const notes = page.getByLabel(t.notes);
  await notes.fill("  तार ठीक से जोड़े  ");
  await expect(page.getByText(format(t.notesCount, { count: "  तार ठीक से जोड़े  ".length }))).toBeVisible();
  await expectBigTapTargets(page);

  // A double tap sends once.
  await submitButton(page).dblclick();
  await expect(page.getByRole("button", { name: t.saving, exact: true })).toBeDisabled();
  await expect(field(page, t.worker)).toBeDisabled();
  release();
  await expect(page.getByText(format(t.saved, { name: label() }))).toBeVisible();
  expect(sent).toHaveLength(1);
  expect(sent[0].postDataJSON()).toEqual({
    workerProfileId: pilot.worker.workerProfileId,
    taskId: pilot.task.id,
    listId: pilot.list.id,
    score: 73,
    // The local time read in the browser's zone (IST), sent as an instant.
    conductedAt: istInstant(conducted),
    notes: "तार ठीक से जोड़े",
  });
  expect((await sent[0].response())!.status()).toBe(201);

  // Marks and notes are cleared; the worker and task stay for the next test.
  await expect(field(page, t.score)).toHaveValue("");
  await expect(notes).toHaveValue("");
  await expect(field(page, t.worker)).toHaveValue(String(pilot.worker.workerProfileId));
  await expect(field(page, t.task)).toHaveValue(String(pilot.task.id));
  // The time is back to now, for the next test. (The test's own time is now too,
  // to the minute, so only how far from now is checked.)
  const reset = Date.now() - new Date(istInstant(await when.inputValue())).getTime();
  expect(Math.abs(reset)).toBeLessThan(3 * 60 * 1000);

  // Listed again from the server, newest first.
  const rows = pastSection(page).getByRole("listitem");
  await expect(rows).toHaveCount(2);
  await expect(rows.nth(0)).toContainText(pilot.task.nameHi);
  await expect(rows.nth(0)).toContainText(format(t.pastMarks, { score: 73 }));
  await expect(rows.nth(0)).toContainText(format(t.pastNotes, { notes: "तार ठीक से जोड़े" }));
  await expect(rows.nth(0)).toContainText(format(t.pastWhen, { time: "" }).trim());
  await expect(rows.nth(1)).toContainText(format(t.pastMarks, { score: 41 }));
  // Nothing of the other assessor's test, anywhere.
  const text = await pageText(page);
  expect(text).not.toContain(otherNotes);
  expect(text).not.toContain(format(t.pastMarks, { score: 59 }));

  const stored = await api<PracticalTestDto[]>(
    "GET",
    `/api/v1/pilot/practical-tests?workerProfileId=${pilot.worker.workerProfileId}`,
    undefined,
    await pinToken(pilot.assessor),
  );
  // The server sends this assessor only their own; the admin sees all three.
  expect(stored.map((each) => each.score)).toEqual([41, 73]);
  const { token: adminToken } = await api<{ token: string }>("POST", "/api/v1/auth/login", ADMIN);
  const all = await api<PracticalTestDto[]>(
    "GET",
    `/api/v1/pilot/practical-tests?workerProfileId=${pilot.worker.workerProfileId}`,
    undefined,
    adminToken,
  );
  expect(all.map((each) => each.score)).toEqual([41, 59, 73]);
  expect(new Date(stored[1].conductedAt).toISOString()).toBe(istInstant(conducted));

  // The namesake has none of them.
  await field(page, t.worker).selectOption(String(namesakeId));
  await expect(page.getByText(t.noPast)).toBeVisible();
});

test("scoreOver100IsBlockedClientSide", async ({ page }) => {
  const sent = testsSent(page);
  await logIn(page);
  await choose(page);

  const score = field(page, t.score);
  const cases: [string, string][] = [
    ["101", t.problems.scoreRange],
    ["1000", t.problems.scoreRange],
    ["7.5", t.problems.scoreWhole],
    ["-1", t.problems.scoreWhole],
    ["1e2", t.problems.scoreWhole],
    ["+5", t.problems.scoreWhole],
    ["", t.problems.scoreMissing],
  ];
  for (const [typed, problem] of cases) {
    await score.fill(typed);
    await submitButton(page).click();
    await expect(page.getByRole("alert").filter({ hasText: problem }), typed).toBeVisible();
    await expect(score).toHaveAttribute("aria-invalid", "true");
  }
  // A time ahead of now is refused too.
  await score.fill("60");
  await field(page, t.conductedAt).fill(`${dayInZone(-2)}T10:00`);
  await submitButton(page).click();
  await expect(page.getByRole("alert").filter({ hasText: t.problems.future })).toBeVisible();
  expect(sent).toHaveLength(0);

  // 100 is allowed.
  await score.fill("100");
  await field(page, t.conductedAt).fill(minuteInZone());
  const response = page.waitForResponse((r) => r.request().method() === "POST" && r.url().endsWith("/practical-tests"));
  await submitButton(page).click();
  expect((await response).status()).toBe(201);
  expect(sent).toHaveLength(1);
  expect(sent[0].postDataJSON().score).toBe(100);
  // Next's route announcer is an alert too, outside main.
  await expect(page.getByRole("main").getByRole("alert")).toHaveCount(0);
});

const levels = (messages: typeof hi | typeof en) => Object.values(messages.score.level);
// The competency index, wherever it would show, and its label.
const competencyStrings = (messages: typeof hi | typeof en) => [
  ...levels(messages),
  messages.score.experimental,
  messages.score.cardTitle,
  messages.score.notEnough,
  messages.score.strength,
];

/** All the page says: its text, its options' labels and any text held in attributes. */
const pageText = (page: Page) =>
  page.evaluate(() =>
    [
      document.body.innerText,
      ...Array.from(document.querySelectorAll("option, optgroup"), (e) => (e as HTMLOptionElement).label + e.textContent),
      ...Array.from(document.querySelectorAll("[aria-label], [title], [placeholder], [alt]"), (e) =>
        ["aria-label", "title", "placeholder", "alt"].map((name) => e.getAttribute(name) ?? "").join(" "),
      ),
      document.title,
    ].join("\n"),
  );

const FORBIDDEN = /\/competency|\/skill-card|\/me\/evidence|\/assessments\/queue|\/pilot\/export/;
const ALLOWED = [
  /^POST \/api\/v1\/auth\/(pin-login|refresh)$/,
  /^GET \/api\/v1\/pilot\/workers$/,
  /^GET \/api\/v1\/trades$/,
  /^GET \/api\/v1\/trades\/[^/]+\/tasks$/,
  // Which tasks can be tested: the lists, which hold nothing of any worker.
  /^GET \/api\/v1\/pilot\/practical-test-lists\/current$/,
  /^GET \/api\/v1\/pilot\/practical-tests\?workerProfileId=\d+$/,
  /^POST \/api\/v1\/pilot\/practical-tests$/,
];

test("assessorPageHasNoScoreOrLevel", async ({ page }) => {
  // The worker has a competency score to hide: two approvals of real work.
  const photo = readFileSync(PHOTO);
  for (const rating of [5, 4]) {
    const id = await submitEvidence(pilot, photo);
    await assess(pilot.mentors[0], id, { decision: "APPROVED", rating });
    await assess(pilot.mentors[1], id, { decision: "APPROVED", rating });
  }
  const requests = apiRequests(page);
  await logIn(page);
  await choose(page);
  await field(page, t.score).fill("88");
  await field(page, t.conductedAt).fill(minuteInZone());
  await page.getByLabel(t.notes).fill("ठीक");
  await submitButton(page).click();
  await expect(pastSection(page).getByRole("listitem")).toHaveCount(1);

  const hindi = await pageText(page);
  for (const text of competencyStrings(hi)) expect(hindi, text).not.toContain(text);

  await page.getByRole("button", { name: hi.common.switchLanguage }).click();
  await expect(page.getByRole("heading", { level: 1, name: en.home.assessor })).toBeVisible();
  const english = await pageText(page);
  for (const text of competencyStrings(en)) expect(english, text).not.toContain(text);

  // Nothing about the worker's competency was even asked for.
  expect(requests.filter((request) => FORBIDDEN.test(request))).toEqual([]);
  for (const request of requests) {
    expect(ALLOWED.some((allowed) => allowed.test(request)), request).toBe(true);
  }
  expect(requests).toContain("POST /api/v1/pilot/practical-tests");
});
