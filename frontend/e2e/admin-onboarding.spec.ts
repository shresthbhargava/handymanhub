import { randomBytes, randomInt } from "node:crypto";
import { expect, test, type Page, type Request } from "@playwright/test";
import type { MentorSummary, PilotWorker, TradeResponse } from "../src/lib/api/types";
// Hindi is the default, so these are the strings a first visit shows.
import hi from "../src/i18n/messages/hi.json" with { type: "json" };
import { ADMIN, api, pinToken, seedPilot } from "./fixtures";

// page.route misses some requests from a page the service worker controls: in about
// one run in twenty the app's calls went straight to the server. Off, as in mentor.spec.ts.
test.use({ serviceWorkers: "block" });

let pilot: Awaited<ReturnType<typeof seedPilot>>;

test.beforeEach(async () => {
  pilot = await seedPilot();
});

const t = hi.admin;
const digits = (count: number) => Array.from({ length: count }, () => randomInt(10)).join("");
const newPhone = () => `${randomInt(6, 10)}${digits(9)}`;
const unique = (role: string) => `E2E ${role} ${randomBytes(3).toString("hex")}`;
const fill = (text: string, value: string) => text.replace(/\{\w+\}/, value);

type Admin = { token: string; userId: number };
const adminSession = () => api<Admin>("POST", "/api/v1/auth/login", ADMIN);
const adminGet = async <T>(path: string) => api<T>("GET", path, undefined, (await adminSession()).token);
const pilotWorkers = () => adminGet<PilotWorker[]>("/api/v1/pilot/workers");

/** Every public listing with this name. Only the admin is shown the phones. */
async function listingsNamed(name: string) {
  const page = await adminGet<{ content: { id: number; name: string; phone: string }[] }>(
    "/api/v1/workers?size=2000&sort=id,desc",
  );
  return page.content.filter((listing) => listing.name === name);
}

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

const openOnboard = (page: Page) => open(page, t.onboard, "/admin/onboard/");
const openWorkers = (page: Page) => open(page, t.workers, "/admin/workers/");

const button = (page: Page, name: string) => page.getByRole("button", { name, exact: true });
const field = (page: Page, name: string) => page.getByLabel(name, { exact: true });
const alert = (page: Page, text: string) => page.getByRole("alert").filter({ hasText: text });
const agreed = (page: Page) => page.getByRole("checkbox", { name: t.agreed });

type Worker = { name: string; phone: string; pin: string };

/** Everything but the tick. */
async function fillWorker(page: Page, worker: Worker, mentorName = pilot.mentors[0].name) {
  await field(page, t.name).fill(worker.name);
  await field(page, t.phone).fill(worker.phone);
  await field(page, t.pin).fill(worker.pin);
  await field(page, t.dailyRate).fill("650");
  await field(page, t.district).fill("Bhopal");
  await field(page, t.trade).selectOption(String(pilot.trade.id));
  await field(page, t.supervisor).selectOption({ label: mentorName });
  await page.getByRole("radio", { name: t.self }).check();
}

function writes(page: Page) {
  const sent: Request[] = [];
  page.on("request", (request) => {
    if (["POST", "PUT"].includes(request.method()) && /\/api\/v1\/(admin\/)?workers/.test(request.url())) {
      sent.push(request);
    }
  });
  return () => sent.map((r) => `${r.method()} ${new URL(r.url()).pathname.replace(/\/\d+$/, "/{id}")}`);
}

async function expectBigTapTargets(page: Page) {
  const targets = "button, a, summary, select, input:not([type=radio]):not([type=checkbox]), label:has(input[type=radio]), label:has(input[type=checkbox])";
  for (const target of await page.locator(targets).all()) {
    if (!(await target.isVisible())) continue;
    const box = (await target.boundingBox())!;
    expect(Math.min(box.width, box.height), await target.evaluate((e) => e.outerHTML)).toBeGreaterThanOrEqual(48);
  }
}

test("adminOnboardsAWorkerWhoCanThenLogIn", async ({ page }) => {
  const mentor = { name: unique("Mentor"), phone: newPhone(), pin: digits(6) };
  const assessor = { name: unique("Assessor"), phone: newPhone(), pin: digits(6) };
  const worker = { name: unique("Worker"), phone: newPhone(), pin: digits(6) };
  await openOnboard(page);

  await page.getByRole("tab", { name: t.tabs.mentor }).click();
  await field(page, t.name).fill(mentor.name);
  await field(page, t.phone).fill(mentor.phone);
  await field(page, t.pin).fill(mentor.pin);
  await field(page, t.trade).selectOption(String(pilot.trade.id));
  await field(page, t.years).fill("5");
  await expectBigTapTargets(page);
  await button(page, t.createMentor).click();
  await expect(page.getByText(fill(t.created, mentor.name))).toBeVisible();
  await expect(field(page, t.pin)).toHaveValue("");

  await page.getByRole("tab", { name: t.tabs.assessor }).click();
  await field(page, t.name).fill(assessor.name);
  await field(page, t.phone).fill(assessor.phone);
  await field(page, t.pin).fill(assessor.pin);
  await button(page, t.createAssessor).click();
  await expect(page.getByText(fill(t.created, assessor.name))).toBeVisible();
  await expect(field(page, t.pin)).toHaveValue("");

  await page.getByRole("tab", { name: t.tabs.worker }).click();
  // Typed the way a phone's contacts would give it.
  await fillWorker(page, { ...worker, phone: `+91 ${worker.phone.slice(0, 5)} ${worker.phone.slice(5)}` }, mentor.name);
  // Only the chosen trade's mentors, and "none".
  await expect(field(page, t.supervisor).getByRole("option")).toHaveCount(4);
  await page.getByRole("radio", { name: t.witnessed }).check();
  await expect(page.getByText("आपकी मर्ज़ी")).toBeVisible();
  await expect(page.getByText(fill(t.consentVersion, "consent-v1"))).toBeVisible();
  await agreed(page).check();
  await expectBigTapTargets(page);

  const listed = page.waitForRequest((r) => r.method() === "POST" && r.url().endsWith("/api/v1/workers"));
  const onboarded = page.waitForRequest((r) => r.method() === "POST" && r.url().endsWith("/api/v1/admin/workers"));
  await button(page, t.createWorker).click();
  // No pincode: the runbook's rule.
  expect((await listed).postDataJSON()).toEqual({ name: worker.name, phone: worker.phone, dailyRate: 650 });
  expect((await onboarded).postDataJSON().consent).toEqual({
    version: "consent-v1",
    language: "hi",
    method: "WITNESSED",
    witnessUserId: (await adminSession()).userId,
  });
  await expect(page.getByText(fill(t.created, worker.name))).toBeVisible();
  await expect(field(page, t.pin)).toHaveValue("");
  await expect(agreed(page)).not.toBeChecked();
  expect(await page.evaluate(() => sessionStorage.getItem("hunarsetu.pendingListing"))).toBeNull();

  const mentors = await adminGet<MentorSummary[]>("/api/v1/admin/mentors");
  const supervisor = mentors.find((m) => m.name === mentor.name)!;
  expect((await pilotWorkers()).find((w) => w.name === worker.name)).toMatchObject({
    supervisingMentorProfileId: supervisor.mentorProfileId,
    district: "Bhopal",
  });
  await pinToken(mentor);
  await pinToken(assessor);

  await button(page, hi.common.logout).click();
  // The admin's forms have fields of the same names.
  await expect(page).toHaveURL("/login/");
  await field(page, hi.login.phone).fill(worker.phone);
  await field(page, hi.login.pin).fill(worker.pin);
  await page.getByRole("button", { name: hi.login.submit }).click();
  await expect(page).toHaveURL("/worker/");
  await expect(page.getByRole("heading", { level: 1, name: fill(hi.home.greeting, worker.name) })).toBeVisible();
});

test("aMentorsNewTradeIsMadeInTheFormAndAnAlikeOneIsChosen", async ({ page }) => {
  const suffix = randomBytes(3).toString("hex").toUpperCase();
  const trade = { nameHi: `पत्थर तराशी ${suffix}`, nameEn: `Stone carving ${suffix}` };
  const mentor = { name: unique("Mentor"), phone: newPhone(), pin: digits(6) };
  await openOnboard(page);
  await page.getByRole("tab", { name: t.tabs.mentor }).click();

  await field(page, t.trade).selectOption({ label: t.newTradeOption });
  await field(page, t.nameHi).fill(trade.nameHi);
  await field(page, t.nameEn).fill(trade.nameEn);
  await expect(field(page, t.tradeCode)).toHaveValue(`STONE_CARVING_${suffix}`);
  await button(page, t.createTrade).click();
  await expect(page.getByText(fill(t.added, trade.nameHi))).toBeVisible();
  await expect(field(page, t.trade).locator("option:checked")).toHaveText(trade.nameHi);

  await field(page, t.name).fill(mentor.name);
  await field(page, t.phone).fill(mentor.phone);
  await field(page, t.pin).fill(mentor.pin);
  await field(page, t.years).fill("20");
  await button(page, t.createMentor).click();
  await expect(page.getByText(fill(t.created, mentor.name))).toBeVisible();
  await expect(page.getByText(t.newTradeAdded)).toBeVisible();
  const made = (await adminGet<TradeResponse[]>("/api/v1/trades")).find((each) => each.nameEn === trade.nameEn)!;
  const mentors = await adminGet<MentorSummary[]>("/api/v1/admin/mentors");
  expect(mentors.find((m) => m.name === mentor.name)?.tradeId).toBe(made.id);

  // The same trade, spelled differently, is chosen instead of made again.
  await field(page, t.trade).selectOption({ label: t.newTradeOption });
  await field(page, t.nameHi).fill(`  ${trade.nameHi.replace(" ", "  ")} `);
  await field(page, t.nameEn).fill(trade.nameEn.toLowerCase());
  await button(page, t.createTrade).click();
  await expect(page.getByText(fill(t.tradeExists, trade.nameHi))).toBeVisible();
  await expect(field(page, t.trade)).toHaveValue(String(made.id));

  await page.getByRole("link", { name: fill(t.addTasksFor, trade.nameHi) }).click();
  await expect(page).toHaveURL(`/admin/catalogue/?trade=${made.code}`);
  await expect(field(page, t.trade)).toHaveValue(String(made.id));
  await expect(page.getByText(t.noTasks)).toBeVisible();
});

test("onboardingRetryReusesTheListing", async ({ page }) => {
  // The mentor's number has an account but no listing.
  const worker = { name: unique("Worker"), phone: pilot.mentors[0].phone, pin: digits(6) };
  const sent = writes(page);
  await openOnboard(page);
  await fillWorker(page, worker);
  await agreed(page).check();
  await button(page, t.createWorker).click();
  await expect(alert(page, t.problems.phoneTaken)).toBeVisible();
  await expect(field(page, t.phone)).toHaveAttribute("aria-invalid", "true");
  const [first] = await listingsNamed(worker.name);
  expect(await page.evaluate(() => sessionStorage.getItem("hunarsetu.pendingListing"))).toBe(
    JSON.stringify({ listingId: first.id }),
  );

  // Even after a reload, which empties the form.
  await page.reload();
  await expect(page.getByText(fill(t.pendingListing, worker.name))).toBeVisible();
  const corrected = { ...worker, phone: newPhone() };
  await fillWorker(page, corrected);
  await agreed(page).check();
  await button(page, t.createWorker).click();

  await expect(page.getByText(fill(t.created, worker.name))).toBeVisible();
  expect(await listingsNamed(worker.name)).toEqual([
    expect.objectContaining({ id: first.id, phone: corrected.phone }),
  ]);
  expect(sent()).toEqual([
    "POST /api/v1/workers",
    "POST /api/v1/admin/workers",
    "PUT /api/v1/workers/{id}",
    "POST /api/v1/admin/workers",
  ]);
  expect(await page.evaluate(() => sessionStorage.getItem("hunarsetu.pendingListing"))).toBeNull();
  await pinToken(corrected);
});

test("aNewWorkerDoesNotTakeOverTheUnfinishedListing", async ({ page }) => {
  const first = { name: unique("Worker"), phone: pilot.mentors[0].phone, pin: digits(6) };
  await openOnboard(page);
  await fillWorker(page, first);
  await agreed(page).check();
  await button(page, t.createWorker).click();
  await expect(alert(page, t.problems.phoneTaken)).toBeVisible();

  await button(page, t.newWorker).click();
  await expect(field(page, t.name)).toHaveValue("");
  await expect(field(page, t.pin)).toHaveValue("");
  const second = { name: unique("Worker"), phone: newPhone(), pin: digits(6) };
  await fillWorker(page, second);
  await agreed(page).check();
  await button(page, t.createWorker).click();

  await expect(page.getByText(fill(t.created, second.name))).toBeVisible();
  expect(await listingsNamed(first.name)).toEqual([expect.objectContaining({ phone: first.phone })]);
  expect(await listingsNamed(second.name)).toHaveLength(1);
});

// The account was made, but the phone never heard so.
test("aLostAnswerDoesNotRenameTheOnboardedWorker", async ({ page }) => {
  const worker = { name: unique("Worker"), phone: newPhone(), pin: digits(6) };
  await openOnboard(page);
  await page.route("**/api/v1/admin/workers", async (route) => {
    if (route.request().method() !== "POST") return route.fallback();
    // The server makes the account; whatever happens, the phone never hears so.
    try {
      await route.fetch();
    } finally {
      await route.abort();
    }
  });
  await fillWorker(page, worker);
  await agreed(page).check();
  await button(page, t.createWorker).click();
  await expect(alert(page, t.problems.network)).toBeVisible();
  await page.unroute("**/api/v1/admin/workers");

  const sent = writes(page);
  await field(page, t.phone).fill(newPhone());
  await button(page, t.createWorker).click();

  await expect(page.getByText(fill(t.alreadyOnboarded, worker.name))).toBeVisible();
  expect(sent()).toEqual([]);
  expect(await listingsNamed(worker.name)).toEqual([expect.objectContaining({ phone: worker.phone })]);
  expect(await page.evaluate(() => sessionStorage.getItem("hunarsetu.pendingListing"))).toBeNull();
});

test("aNumberFromAnotherListingIsExplained", async ({ page }) => {
  const worker = { name: unique("Worker"), phone: pilot.mentors[0].phone, pin: digits(6) };
  await openOnboard(page);
  await fillWorker(page, worker);
  await agreed(page).check();
  await button(page, t.createWorker).click();
  await expect(alert(page, t.problems.phoneTaken)).toBeVisible();

  // The pilot worker's number is on their listing.
  await field(page, t.phone).fill(pilot.worker.phone);
  await button(page, t.createWorker).click();

  await expect(alert(page, t.problems.listingPhoneTaken)).toBeVisible();
  await expect(field(page, t.phone)).toHaveAttribute("aria-invalid", "true");
  expect(await listingsNamed(worker.name)).toEqual([expect.objectContaining({ phone: worker.phone })]);
});

// Without the listing's name the admin can't tell whose it is, so nothing may be sent over it.
test("anUnreadableUnfinishedListingBlocksSubmitUntilRetried", async ({ page }) => {
  const worker = { name: unique("Worker"), phone: pilot.mentors[0].phone, pin: digits(6) };
  await openOnboard(page);
  await fillWorker(page, worker);
  await agreed(page).check();
  await button(page, t.createWorker).click();
  await expect(alert(page, t.problems.phoneTaken)).toBeVisible();

  await page.route("**/api/v1/workers/*", (route) =>
    route.request().method() === "GET" ? route.abort() : route.fallback(),
  );
  await page.reload();
  await expect(page.getByText(t.pendingUnknown)).toBeVisible();
  const sent = writes(page);
  const corrected = { ...worker, phone: newPhone() };
  await fillWorker(page, corrected);
  await agreed(page).check();
  await expect(button(page, t.createWorker)).toBeDisabled();
  await field(page, t.district).press("Enter");
  await expectBigTapTargets(page);

  await page.unroute("**/api/v1/workers/*");
  await button(page, t.retry).click();
  await expect(page.getByText(fill(t.pendingListing, worker.name))).toBeVisible();
  await expect(page.getByText(t.pendingUnknown)).toHaveCount(0);
  expect(sent()).toEqual([]);
  await button(page, t.createWorker).click();

  await expect(page.getByText(fill(t.created, worker.name))).toBeVisible();
  expect(await listingsNamed(worker.name)).toEqual([expect.objectContaining({ phone: corrected.phone })]);
});

// The retry still needs the listing after a new login; the banner is what keeps that safe.
test("theUnfinishedListingIsStillThereAfterLoggingInAgain", async ({ page }) => {
  const worker = { name: unique("Worker"), phone: pilot.mentors[0].phone, pin: digits(6) };
  const sent = writes(page);
  await openOnboard(page);
  await fillWorker(page, worker);
  await agreed(page).check();
  await button(page, t.createWorker).click();
  await expect(alert(page, t.problems.phoneTaken)).toBeVisible();

  await button(page, hi.common.logout).click();
  await expect(page).toHaveURL("/login/");
  // The same tab, so the same sessionStorage.
  await openOnboard(page);

  await expect(page.getByText(fill(t.pendingListing, worker.name))).toBeVisible();
  const corrected = { ...worker, phone: newPhone() };
  await fillWorker(page, corrected);
  await agreed(page).check();
  await button(page, t.createWorker).click();

  await expect(page.getByText(fill(t.created, worker.name))).toBeVisible();
  expect(await listingsNamed(worker.name)).toEqual([expect.objectContaining({ phone: corrected.phone })]);
  expect(sent().filter((call) => call === "POST /api/v1/workers")).toHaveLength(1);
});

test("consentMustBeTicked", async ({ page }) => {
  const sent = writes(page);
  await openOnboard(page);
  await fillWorker(page, { name: unique("Worker"), phone: newPhone(), pin: digits(6) });
  const create = button(page, t.createWorker);
  await expect(create).toBeDisabled();
  // Enter must not get round the disabled button.
  await field(page, t.district).press("Enter");
  await agreed(page).check();
  await expect(create).toBeEnabled();

  // Another language is another text, which has not been read out.
  await field(page, t.language).selectOption("en");
  await expect(page.getByText("Your choice")).toBeVisible();
  await expect(agreed(page)).not.toBeChecked();
  await expect(create).toBeDisabled();
  expect(sent()).toEqual([]);
});

const row = (page: Page, name: string) => page.getByRole("listitem").filter({ hasText: name });

test("pinResetLetsTheWorkerLogInWithTheNewPin", async ({ page }) => {
  const pin = pilot.worker.pin === "246810" ? "135790" : "246810";
  await openWorkers(page);
  const mine = row(page, pilot.worker.name);
  await mine.getByRole("button", { name: t.resetPin }).click();
  await mine.getByLabel(t.newPin).fill(pin);
  await expectBigTapTargets(page);
  await mine.getByRole("button", { name: t.save }).click();

  await expect(page.getByText(fill(t.pinSaved, pilot.worker.name))).toBeVisible();
  await expect(mine.getByLabel(t.newPin)).toHaveCount(0);
  await expect(page.getByText(pin)).toHaveCount(0);
  await expect(pinToken(pilot.worker)).rejects.toThrow("401");

  await button(page, hi.common.logout).click();
  // The admin's forms have fields of the same names.
  await expect(page).toHaveURL("/login/");
  await field(page, hi.login.phone).fill(pilot.worker.phone);
  await field(page, hi.login.pin).fill(pin);
  await page.getByRole("button", { name: hi.login.submit }).click();
  await expect(page).toHaveURL("/worker/");
});

test("adminChangesAWorkersSupervisor", async ({ page }) => {
  const [before, after] = pilot.mentors;
  await openWorkers(page);
  const mine = row(page, pilot.worker.name);
  await expect(mine.getByText(fill(t.currentSupervisor, before.name))).toBeVisible();
  await mine.getByRole("button", { name: t.changeSupervisor }).click();
  await mine.getByLabel(t.supervisor, { exact: true }).selectOption({ label: after.name });
  await expectBigTapTargets(page);
  await mine.getByRole("button", { name: t.save }).click();

  await expect(mine.getByText(fill(t.currentSupervisor, after.name))).toBeVisible();
  expect((await pilotWorkers()).find((w) => w.workerProfileId === pilot.worker.workerProfileId)).toMatchObject({
    supervisingMentorProfileId: after.mentorProfileId,
  });
});

test("withdrawalNeedsTheTypedNameAndRemovesTheWorkerFromTheList", async ({ page }) => {
  const { name, workerProfileId } = pilot.worker;
  await openWorkers(page);
  await expect(row(page, name)).toHaveCount(1);
  // Gone if the page is loaded again.
  await page.evaluate(() => Object.assign(window, { notReloaded: true }));
  // Namesakes are told apart by the number, on the row and again in the dialog.
  const id = fill(t.workerId, String(workerProfileId));
  await expect(row(page, name).getByText(id, { exact: true })).toBeVisible();
  await row(page, name).getByRole("button", { name: t.withdraw }).click();

  const dialog = page.getByRole("dialog");
  await expect(dialog.getByText(id, { exact: true })).toBeVisible();
  await expect(dialog.getByText("Bhopal", { exact: true })).toBeVisible();
  await expect(dialog.getByText(fill(t.currentSupervisor, pilot.mentors[0].name))).toBeVisible();
  await expect(dialog.getByText(t.withdrawWarning)).toBeVisible();
  const confirm = dialog.getByRole("button", { name: t.confirmWithdraw });
  const typed = dialog.getByRole("textbox");
  await expect(confirm).toBeDisabled();
  for (const wrong of [name.slice(0, -1), name.toLowerCase(), pilot.mentors[0].name]) {
    await typed.fill(wrong);
    await expect(confirm).toBeDisabled();
    await typed.press("Enter");
  }
  expect((await pilotWorkers()).map((w) => w.workerProfileId)).toContain(workerProfileId);

  await typed.fill(`  ${name} `);
  await expectBigTapTargets(page);
  await confirm.click();

  await expect(page.getByText(t.withdrawn)).toBeVisible();
  await expect(dialog).toHaveCount(0);
  await expect(row(page, name)).toHaveCount(0);
  expect(await page.evaluate(() => "notReloaded" in window)).toBe(true);
  expect((await pilotWorkers()).map((w) => w.workerProfileId)).not.toContain(workerProfileId);
  await expect(pinToken(pilot.worker)).rejects.toThrow("401");
});
