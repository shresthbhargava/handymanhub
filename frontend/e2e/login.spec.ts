import { expect, test, type Page } from "@playwright/test";
// Hindi is the default, so these are the strings a first visit shows.
import hi from "../src/i18n/messages/hi.json" with { type: "json" };
import { ADMIN, seedPilot, type Person } from "./fixtures";

let pilot: Awaited<ReturnType<typeof seedPilot>>;

test.beforeAll(async () => {
  pilot = await seedPilot();
});

async function pinLogin(page: Page, { phone, pin }: Pick<Person, "phone" | "pin">) {
  await page.goto("/login/");
  await page.getByLabel(hi.login.phone).fill(phone);
  await page.getByLabel(hi.login.pin, { exact: true }).fill(pin);
  await page.getByRole("button", { name: hi.login.submit }).click();
}

const heading = (page: Page, name: string) => page.getByRole("heading", { level: 1, name });
const greeting = (page: Page) => heading(page, hi.home.greeting.replace("{name}", pilot.worker.name));

test("workerPinLoginLandsOnWorkerHome", async ({ page }) => {
  // With no session, the root sends the visitor to log in.
  await page.goto("/");
  await expect(page).toHaveURL("/login/");

  await pinLogin(page, pilot.worker);

  await expect(page).toHaveURL("/worker/");
  await expect(greeting(page)).toBeVisible();
});

test("mentorLandsOnMentorQueue", async ({ page }) => {
  await pinLogin(page, pilot.mentors[0]);

  await expect(page).toHaveURL("/mentor/");
  await expect(heading(page, hi.home.mentor)).toBeVisible();

  // Logging out forgets the user: the root leads to the login screen again.
  await page.getByRole("button", { name: hi.common.logout }).click();
  await expect(page).toHaveURL("/login/");
  await page.goto("/");
  await expect(page).toHaveURL("/login/");
});

test("adminEmailLoginLandsOnAdmin", async ({ page }) => {
  await page.goto("/login/");
  await page.getByRole("tab", { name: hi.login.emailTab }).click();
  await page.getByLabel(hi.login.email, { exact: true }).fill(ADMIN.email);
  await page.getByLabel(hi.login.password).fill(ADMIN.password);
  await page.getByRole("button", { name: hi.login.submit }).click();

  await expect(page).toHaveURL("/admin/");
  await expect(heading(page, hi.home.admin)).toBeVisible();
});

test("wrongPinShowsTheMessageAndStays", async ({ page }) => {
  const wrong = pilot.worker.pin === "000000" ? "111111" : "000000";

  await pinLogin(page, { phone: pilot.worker.phone, pin: wrong });

  await expect(page.getByRole("alert").filter({ hasText: hi.login.invalid })).toBeVisible();
  await expect(page).toHaveURL("/login/");
});

test("workerCannotOpenAdmin", async ({ page }) => {
  await pinLogin(page, pilot.worker);
  await expect(page).toHaveURL("/worker/");

  await page.goto("/admin/");

  await expect(page).toHaveURL("/worker/");
  await expect(greeting(page)).toBeVisible();
  await expect(heading(page, hi.home.admin)).toHaveCount(0);
});

/** The keys of what this phone keeps for offline use, "saved:<userId>:<path>". */
const savedKeys = (page: Page) =>
  page.evaluate(
    () =>
      new Promise<string[]>((resolve, reject) => {
        const open = indexedDB.open("hunarsetu");
        open.onerror = () => reject(open.error);
        open.onsuccess = () => {
          const keys = open.result.transaction("session").objectStore("session").getAllKeys();
          keys.onsuccess = () => {
            open.result.close();
            resolve(keys.result.map(String).filter((key) => key.startsWith("saved:")));
          };
        };
      }),
  );

test("aSignedInUserOpeningLoginGoesToTheirHome", async ({ page }) => {
  await pinLogin(page, pilot.worker);
  await expect(page).toHaveURL("/worker/");

  await page.goto("/login/");

  await expect(page).toHaveURL("/worker/");
  await expect(greeting(page)).toBeVisible();
});

// A login screen left open in one tab while the worker signed in in another.
test("loggingInOverAnotherUsersSessionForgetsWhatWasSavedForThem", async ({ context }) => {
  const stale = await context.newPage();
  await stale.goto("/login/");
  const worker = await context.newPage();
  await pinLogin(worker, pilot.worker);
  await expect(worker).toHaveURL("/worker/");
  await expect.poll(() => savedKeys(worker)).toContainEqual(expect.stringMatching(/^saved:\d+:\/api\/v1\/me\//));
  const [workerKey] = await savedKeys(worker);
  const workerId = workerKey.split(":")[1];

  await stale.getByLabel(hi.login.phone).fill(pilot.mentors[0].phone);
  await stale.getByLabel(hi.login.pin, { exact: true }).fill(pilot.mentors[0].pin);
  await stale.getByRole("button", { name: hi.login.submit }).click();
  await expect(stale).toHaveURL("/mentor/");

  expect((await savedKeys(stale)).filter((key) => key.startsWith(`saved:${workerId}:`))).toEqual([]);
});
