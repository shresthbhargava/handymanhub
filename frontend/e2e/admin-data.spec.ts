import { readFileSync } from "node:fs";
import { randomBytes, randomInt } from "node:crypto";
import { expect, test, type Locator, type Page, type Request } from "@playwright/test";
import type { AssessmentBacklogDto, TaskResponse } from "../src/lib/api/types";
// Hindi is the default, so these are the strings a first visit shows.
import hi from "../src/i18n/messages/hi.json" with { type: "json" };
import { ADMIN, api, assess, seedPilot, submitEvidence } from "./fixtures";

const PHOTO = new URL("./assets/small-1.jpg", import.meta.url);

// page.route misses some requests from a page the service worker controls: in about
// one run in twenty the app's calls went straight to the server. Off, as in mentor.spec.ts.
test.use({ serviceWorkers: "block" });

let pilot: Awaited<ReturnType<typeof seedPilot>>;

test.beforeEach(async () => {
  pilot = await seedPilot();
});

const t = hi.admin;
const fill = (text: string, value: string) => text.replace(/\{\w+\}/, value);
const adminToken = async () => (await api<{ token: string }>("POST", "/api/v1/auth/login", ADMIN)).token;

async function logInAsAdmin(page: Page) {
  await page.goto("/login/");
  // Admins log in from the staff login, with email.
  await page.getByRole("link", { name: hi.login.staff }).click();
  await page.getByLabel(hi.login.email, { exact: true }).fill(ADMIN.email);
  await page.getByLabel(hi.login.password).fill(ADMIN.password);
  await page.getByRole("button", { name: hi.login.submit }).click();
  await expect(page).toHaveURL("/admin/");
}

async function open(page: Page, link: string, url: string) {
  await logInAsAdmin(page);
  await page.getByRole("link", { name: link }).click();
  await expect(page).toHaveURL(url);
}

const button = (page: Page, name: string) => page.getByRole("button", { name, exact: true });
const section = (page: Page, name: string) => page.getByRole("region", { name, exact: true });

async function expectBigTapTargets(page: Page) {
  const targets = "button, a, summary, select, input:not([type=radio]):not([type=checkbox]), label:has(input[type=radio]), label:has(input[type=checkbox])";
  for (const target of await page.locator(targets).all()) {
    if (!(await target.isVisible())) continue;
    const box = (await target.boundingBox())!;
    expect(Math.min(box.width, box.height), await target.evaluate((e) => e.outerHTML)).toBeGreaterThanOrEqual(48);
  }
}

/** A new trade with one task and this many mentors of its own. */
async function seedTrade(mentors: number) {
  const token = await adminToken();
  const suffix = randomBytes(4).toString("hex").toUpperCase();
  const trade = await api<{ id: number; code: string }>(
    "POST",
    "/api/v1/admin/trades",
    { code: `E2E_${suffix}`, nameEn: `Plumbing ${suffix}`, nameHi: `प्लंबिंग ${suffix}` },
    token,
  );
  const nameHi = `नल ठीक करना ${suffix}`;
  const task = await api<{ id: number; code: string }>(
    "POST",
    `/api/v1/admin/trades/${trade.code}/tasks`,
    { code: `E2E_TASK_${suffix}`, nameEn: "Fix a tap", nameHi, difficulty: 2, safetyCritical: false },
    token,
  );
  for (let i = 0; i < mentors; i++) {
    await api("POST", "/api/v1/admin/mentors", {
      name: `E2E Mentor ${randomBytes(3).toString("hex")}`,
      phone: `${randomInt(6, 10)}${Array.from({ length: 9 }, () => randomInt(10)).join("")}`,
      pin: "135790",
      tradeId: trade.id,
      yearsExperience: 4,
    }, token);
  }
  return { trade, task: { ...task, nameHi } };
}

const tasksOf = async (code: string) => api<TaskResponse[]>("GET", `/api/v1/trades/${code}/tasks`);

async function openTask(page: Page, taskNameHi: string) {
  await open(page, t.catalogue, "/admin/catalogue/");
  await page.getByLabel(t.trade, { exact: true }).selectOption(String(pilot.trade.id));
  const row = page.getByRole("listitem").filter({ hasText: taskNameHi });
  await row.getByRole("button", { name: t.editTask }).click();
  return row;
}

/** The PUTs the page sends for tasks. */
function taskWrites(page: Page) {
  const sent: Request[] = [];
  page.on("request", (request) => {
    if (request.method() === "PUT" && /\/api\/v1\/admin\/tasks\/\d+$/.test(request.url())) sent.push(request);
  });
  return sent;
}

const rubricRow = (scope: Locator, id: string) => scope.getByRole("group", { name: fill(t.rubricItem, id), exact: true });

test("overdueItemsAppearFirst", async ({ page }) => {
  const photo = readFileSync(PHOTO);
  // Each has a PRIMARY (the supervisor) and a SECOND_RATER: two mentors in the trade.
  const earlier = await submitEvidence(pilot, photo);
  const later = await submitEvidence(pilot, photo);
  // A trade with one mentor gives one rater; one with none gives nobody.
  const lone = await seedTrade(1);
  const single = await submitEvidence({ ...pilot, task: lone.task }, photo);
  const orphaned = await seedTrade(0);
  const unassigned = await submitEvidence({ ...pilot, task: orphaned.task }, photo);

  // The server's due time is the submit time plus 72 hours, so no item made now can be
  // overdue. Only the flag is rewritten: the later item stays later by dueAt, so
  // putting it first shows the page goes by the API's flag.
  await page.route("**/api/v1/admin/assessment-backlog", async (route) => {
    const response = await route.fetch();
    const backlog = (await response.json()) as AssessmentBacklogDto;
    backlog.open = backlog.open.map((item) => (item.evidenceId === later ? { ...item, overdue: true } : item));
    await route.fulfill({ response, json: backlog });
  });
  await logInAsAdmin(page);

  const open = section(page, t.openSection);
  await expect(open.getByRole("listitem").filter({ hasText: later })).toHaveCount(2);
  const items = await open.getByRole("listitem").evaluateAll((rows) =>
    rows.map((row) => ({ text: row.textContent ?? "", overdue: row.classList.contains("overdue") })),
  );
  const firstIndex = (id: string) => items.findIndex((item) => item.text.includes(id));
  expect(firstIndex(later)).toBeLessThan(firstIndex(earlier));
  // Every overdue item comes before every other one.
  const flags = items.map((item) => item.overdue);
  expect(flags).toEqual([...flags].sort((a, b) => Number(b) - Number(a)));

  const laterRows = open.getByRole("listitem").filter({ hasText: later });
  await expect(laterRows.getByText(t.overdue)).toHaveCount(2);
  await expect(open.getByRole("listitem").filter({ hasText: earlier }).getByText(t.overdue)).toHaveCount(0);
  // Mentor names, joined from /admin/mentors.
  await expect(laterRows.filter({ hasText: t.reasons.PRIMARY })).toContainText(fill(t.assignedTo, pilot.mentors[0].name));
  await expect(laterRows.filter({ hasText: t.reasons.SECOND_RATER })).toContainText(
    fill(t.assignedTo, pilot.mentors[1].name),
  );

  await expect(section(page, t.singleRater).getByText(single)).toBeVisible();
  await expect(section(page, t.singleRater).getByText(later)).toHaveCount(0);

  const orphans = section(page, t.unassigned);
  await expect(orphans.getByText(unassigned)).toBeVisible();
  await expect(orphans).toHaveClass(/danger/);
  const help = orphans.getByRole("link", { name: t.unassignedHelp });
  expect(await help.getAttribute("href")).toMatch(/docs\/runbook\.md#unassigned-evidence$/);

  // The ratings to look at stay closed until tapped; the summary is a big tap target, and so is what it opens.
  const ratings = section(page, t.collusionTitle);
  const summary = ratings.locator("summary");
  await expect(summary).toBeVisible();
  await expect(ratings.getByRole("link", { name: t.collusionRunbook })).toBeHidden();
  await expectBigTapTargets(page);
  await summary.click();
  await expect(ratings.getByRole("link", { name: t.collusionRunbook })).toBeVisible();
  await expectBigTapTargets(page);
});

test("rubricEditRoundTrips", async ({ page }) => {
  const sent = taskWrites(page);
  const row = await openTask(page, pilot.task.nameHi);
  await expect(rubricRow(row, "r1").getByLabel(t.textEn)).toHaveValue("Correct polarity");

  // Nothing may be saved with an empty checklist, nor with a blank text.
  await rubricRow(row, "r1").getByRole("button", { name: t.removeItem }).click();
  await rubricRow(row, "r2").getByRole("button", { name: t.removeItem }).click();
  await row.getByRole("button", { name: t.save }).click();
  await expect(row.getByRole("alert").filter({ hasText: t.problems.rubricEmpty })).toBeVisible();

  await row.getByRole("button", { name: t.cancel }).click();
  await row.getByRole("button", { name: t.editTask }).click();
  await rubricRow(row, "r1").getByRole("button", { name: t.removeItem }).click();
  await row.getByRole("button", { name: t.addItem }).click();
  // After r2 comes r3; and once r3 is removed, r4: an id is never given out twice.
  await rubricRow(row, "r3").getByRole("button", { name: t.removeItem }).click();
  await row.getByRole("button", { name: t.addItem }).click();
  const added = rubricRow(row, "r4");
  await row.getByRole("button", { name: t.save }).click();
  await expect(row.getByRole("alert").filter({ hasText: t.problems.rubricText })).toBeVisible();
  expect(sent).toHaveLength(0);

  await added.getByLabel(t.textEn).fill("Earth wire connected");
  await added.getByLabel(t.textHi).fill("अर्थ तार जुड़ा है");
  await added.getByRole("button", { name: t.moveUp }).click();
  await rubricRow(row, "r2").getByLabel(t.textHi).fill("साफ़-सुथरी फिनिश");
  await expectBigTapTargets(page);
  const put = page.waitForRequest((r) => r.method() === "PUT" && r.url().endsWith(`/api/v1/admin/tasks/${pilot.task.id}`));
  await row.getByRole("button", { name: t.save }).click();

  const expected = [
    { id: "r4", textEn: "Earth wire connected", textHi: "अर्थ तार जुड़ा है" },
    { id: "r2", textEn: "Neat finish", textHi: "साफ़-सुथरी फिनिश" },
  ];
  const body = (await put).postDataJSON();
  expect(JSON.parse(body.rubricJson)).toEqual(expected);
  expect(body).toMatchObject({ nameEn: "Install a wall socket", difficulty: 3, safetyCritical: false, nosCode: null });
  await expect(page.getByText(fill(t.saved, pilot.task.nameHi))).toBeVisible();
  const [stored] = (await tasksOf(pilot.trade.code)).filter((task) => task.id === pilot.task.id);
  expect(JSON.parse(stored.rubricJson!)).toEqual(expected);

  // And it reads back the same way, in the same order.
  await page.reload();
  await page.getByLabel(t.trade, { exact: true }).selectOption(String(pilot.trade.id));
  await page.getByRole("listitem").filter({ hasText: pilot.task.nameHi }).getByRole("button", { name: t.editTask }).click();
  const groups = page.getByRole("group", { name: /r\d/ });
  await expect(groups).toHaveCount(2);
  await expect(groups.nth(0)).toHaveAccessibleName(fill(t.rubricItem, "r4"));
  await expect(groups.nth(1).getByLabel(t.textHi)).toHaveValue("साफ़-सुथरी फिनिश");
  expect(sent).toHaveLength(1);
});

test("editingNameKeepsTheRubric", async ({ page }) => {
  // Ids as the 1A backend allows them: a number is one too.
  const rubricJson = '[{"id":1,"textEn":"Valve closed first","textHi":"पहले वाल्व बंद"},{"id":"seal","textEn":"No leak","textHi":"कोई रिसाव नहीं"}]';
  const suffix = randomBytes(4).toString("hex").toUpperCase();
  const nameHi = `पाइप जोड़ना ${suffix}`;
  const task = await api<TaskResponse>(
    "POST",
    `/api/v1/admin/trades/${pilot.trade.code}/tasks`,
    { code: `E2E_EDIT_${suffix}`, nameEn: "Join a pipe", nameHi, difficulty: 2, safetyCritical: false, nosCode: "PLB/N0101", rubricJson },
    await adminToken(),
  );
  const sent = taskWrites(page);
  const row = await openTask(page, nameHi);
  await expect(rubricRow(row, "1").getByLabel(t.textEn)).toHaveValue("Valve closed first");
  await expect(rubricRow(row, "seal").getByLabel(t.textHi)).toHaveValue("कोई रिसाव नहीं");

  // Changed and changed back is not a change.
  await rubricRow(row, "seal").getByLabel(t.textEn).fill("No leaks");
  await rubricRow(row, "seal").getByLabel(t.textEn).fill("No leak");
  await rubricRow(row, "1").getByRole("button", { name: t.moveDown }).click();
  await rubricRow(row, "1").getByRole("button", { name: t.moveUp }).click();
  await row.getByLabel(t.nameEn, { exact: true }).fill("Join a PVC pipe");
  await row.getByLabel(t.difficulty, { exact: true }).selectOption("4");
  await row.getByLabel(t.safetyCritical).check();
  const put = page.waitForRequest((r) => r.method() === "PUT" && r.url().endsWith(`/api/v1/admin/tasks/${task.id}`));
  await row.getByRole("button", { name: t.save }).click();

  const body = (await put).postDataJSON();
  expect(body).not.toHaveProperty("rubricJson");
  // Left out, the NOS code would be cleared.
  expect(body).toEqual({ nameEn: "Join a PVC pipe", nameHi, difficulty: 4, safetyCritical: true, nosCode: "PLB/N0101" });
  await expect(page.getByText(fill(t.saved, nameHi))).toBeVisible();
  await expect(row.getByText(fill(t.difficultyValue, "4"))).toBeVisible();
  const [stored] = (await tasksOf(pilot.trade.code)).filter((each) => each.id === task.id);
  expect(stored).toMatchObject({ nameEn: "Join a PVC pipe", difficulty: 4, safetyCritical: true, nosCode: "PLB/N0101" });
  expect(stored.rubricJson).toBe(rubricJson);
  expect(sent).toHaveLength(1);
});

test("aSaveInFlightLocksEveryOtherSave", async ({ page }) => {
  // Another task in the trade, so that there is another edit button to try.
  const suffix = randomBytes(4).toString("hex").toUpperCase();
  await api(
    "POST",
    `/api/v1/admin/trades/${pilot.trade.code}/tasks`,
    { code: `E2E_OTHER_${suffix}`, nameEn: "Fit a switch", nameHi: `स्विच लगाना ${suffix}`, difficulty: 2, safetyCritical: false },
    await adminToken(),
  );
  // The edit's answer waits until let go.
  let letGo!: () => void;
  const held = new Promise<void>((resolve) => (letGo = resolve));
  await page.route(`**/api/v1/admin/tasks/${pilot.task.id}`, async (route) => {
    await held;
    await route.continue();
  });
  const posts: string[] = [];
  page.on("request", (r) => r.method() === "POST" && r.url().includes("/api/v1/admin/") && posts.push(r.url()));

  const row = await openTask(page, pilot.task.nameHi);
  await row.getByLabel(t.difficulty, { exact: true }).selectOption("5");
  await row.getByRole("button", { name: t.save }).click();
  await expect(row.getByRole("button", { name: t.saving })).toBeDisabled();

  // While it is out, nothing else on the page can be saved or changed.
  const r1 = rubricRow(row, "r1");
  for (const control of [
    r1.getByLabel(t.textEn),
    r1.getByRole("button", { name: t.removeItem }),
    row.getByRole("button", { name: t.addItem }),
    row.getByRole("button", { name: t.cancel }),
    row.getByLabel(t.nameEn, { exact: true }),
    page.getByRole("listitem").filter({ hasText: `स्विच लगाना ${suffix}` }).getByRole("button", { name: t.editTask }),
    page.getByLabel(t.taskCode, { exact: true }),
    button(page, t.createTask),
    page.getByLabel(t.tradeCode, { exact: true }),
    button(page, t.createTrade),
    page.getByLabel(t.trade, { exact: true }),
  ]) {
    await expect(control).toBeDisabled();
  }

  letGo();
  await expect(page.getByText(fill(t.saved, pilot.task.nameHi))).toBeVisible();
  await expect(row.getByText(fill(t.difficultyValue, "5"))).toBeVisible();

  // Then a task added: the list keeps the edit as well as the new task.
  const form = page.locator("form").filter({ has: page.getByLabel(t.taskCode, { exact: true }) });
  const nameHi = `मीटर लगाना ${suffix}`;
  await form.getByLabel(t.taskCode, { exact: true }).fill(`E2E_NEW_${suffix}`);
  await form.getByLabel(t.nameEn, { exact: true }).fill("Fit a meter");
  await form.getByLabel(t.nameHi, { exact: true }).fill(nameHi);
  await form.getByLabel(t.difficulty, { exact: true }).selectOption("2");
  await form.getByRole("button", { name: t.addItem }).click();
  await rubricRow(form, "r1").getByLabel(t.textEn).fill("Sealed");
  await rubricRow(form, "r1").getByLabel(t.textHi).fill("सील लगी");
  await button(page, t.createTask).click();
  await expect(page.getByText(fill(t.added, nameHi))).toBeVisible();
  await expect(page.getByRole("listitem").filter({ hasText: nameHi })).toHaveCount(1);
  await expect(row.getByText(fill(t.difficultyValue, "5"))).toBeVisible();
  await row.getByRole("button", { name: t.editTask }).click();
  await expect(row.getByLabel(t.difficulty, { exact: true })).toHaveValue("5");
  expect(posts.filter((url) => url.endsWith("/tasks"))).toHaveLength(1);
});

const COMPETENCY_HEADER =
  "worker_pid,trade_code,task_code,difficulty,safety_critical,task_score,task_score_raw,bias_model,n_eff,counted_evidence,practical_test_score,practical_test_date,practical_test_list_version";
const RATINGS_HEADER =
  "evidence_pid,worker_pid,task_code,capture_mode,mentor_pid,assignment_reason,decision,rating,confidence,assessed_at,superseded";
const BIAS_MODEL_HEADER = "run_id,method,computed_at,items_used,mentor_pid,n,leniency,shrunk";

function today() {
  const now = new Date();
  const two = (n: number) => String(n).padStart(2, "0");
  return `${now.getFullYear()}-${two(now.getMonth() + 1)}-${two(now.getDate())}`;
}

test("exportDownloadsAllThreeCsvs", async ({ page }) => {
  // Something to export: one approved item.
  const id = await submitEvidence(pilot, readFileSync(PHOTO));
  await assess(pilot.mentors[0], id, { decision: "APPROVED", rating: 4 });
  await open(page, t.export, "/admin/export/");

  for (const [label, name, path, header] of [
    [t.downloadCompetency, "competency", "competency", COMPETENCY_HEADER],
    [t.downloadRatings, "ratings", "ratings", RATINGS_HEADER],
    [t.downloadBiasModel, "bias-model", "bias_model", BIAS_MODEL_HEADER],
  ]) {
    // Read on either side of the click: a run that crosses midnight may name the file either day.
    const before = today();
    const asked = page.waitForRequest((r) => r.url().endsWith(`/api/v1/pilot/export/${path}.csv`));
    const download = page.waitForEvent("download");
    await button(page, label).click();
    // Fetched with the token, not opened as a link the browser would send without it.
    expect((await asked).headers().authorization).toMatch(/^Bearer /);
    const file = await download;
    expect([before, today()].map((day) => `hunarsetu-${name}-${day}.csv`)).toContain(file.suggestedFilename());
    const text = readFileSync((await file.path())!, "utf8");
    expect(text.split("\r\n")[0]).toBe(header);
    // Before the first bias-model run, bias_model.csv is its header alone.
    if (name !== "bias-model") expect(text.split("\r\n").length).toBeGreaterThan(2);
    await expect(page.getByText(fill(t.downloaded, file.suggestedFilename()))).toBeVisible();
  }
  await expectBigTapTargets(page);

  // What a deployment without PILOT_EXPORT_KEY answers.
  await page.route("**/api/v1/pilot/export/*.csv", (route) =>
    route.fulfill({
      status: 503,
      contentType: "application/json",
      body: JSON.stringify({ status: 503, error: "Service Unavailable", message: "PILOT_EXPORT_KEY is not configured" }),
    }),
  );
  let downloads = 0;
  page.on("download", () => downloads++);
  await button(page, t.downloadRatings).click();
  await expect(page.getByRole("alert").filter({ hasText: t.exportNotConfigured })).toBeVisible();
  expect(downloads).toBe(0);
});

test("competencyShowsTermsAndTheLabel", async ({ page }) => {
  const id = await submitEvidence(pilot, readFileSync(PHOTO));
  // Ratings 3 and 5 at confidence 4: rating 0.75, confidence 0.8, weight 3 × 1 × 0.8.
  await assess(pilot.mentors[0], id, { decision: "APPROVED", rating: 3 });
  await assess(pilot.mentors[1], id, { decision: "APPROVED", rating: 5 });
  await open(page, t.workers, "/admin/workers/");
  await page
    .getByRole("listitem")
    .filter({ hasText: pilot.worker.name })
    .getByRole("link", { name: t.competency })
    .click();
  await expect(page).toHaveURL(`/admin/competency/?workerId=${pilot.worker.workerListingId}`);

  await expect(page.getByRole("heading", { level: 1, name: t.competency })).toBeVisible();
  await expect(page.getByText(fill(t.forWorker, pilot.worker.name))).toBeVisible();
  const table = page.getByRole("table");
  for (const column of Object.values(t.columns)) {
    await expect(table.getByRole("columnheader", { name: column, exact: true })).toBeVisible();
  }
  const row = table.getByRole("row").filter({ hasText: pilot.task.nameHi });
  await expect(row).toHaveCount(1);
  const cells = row.getByRole("cell");
  // (2.4 × 0.75 + 2 × 0.5) / (2.4 + 2)
  await expect(cells.nth(1)).toContainText("0.636");
  await expect(cells.nth(1)).toContainText(hi.score.experimental);
  await expect(cells.nth(2)).toHaveText("1.00");
  await expect(cells.nth(3)).toHaveText("0");
  await expect(cells.nth(4)).toHaveText("1.000");
  await expect(cells.nth(5)).toHaveText("0.800");
  await expect(cells.nth(6)).toHaveText("2.400");
  await expect(cells.nth(7)).toHaveText("0.750");

  // At the top, before any number.
  const label = page.locator("main > .experimental");
  await expect(label).toContainText(hi.score.experimental);
  expect((await label.boundingBox())!.y).toBeLessThan((await table.boundingBox())!.y);
  await expectBigTapTargets(page);
});
