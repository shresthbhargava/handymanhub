import { expect, test, type Page, type Response } from "@playwright/test";
// Hindi is the default, so these are the strings a first visit shows.
import hi from "../src/i18n/messages/hi.json" with { type: "json" };
import { seedPilot } from "./fixtures";

/** Spec 5.1: the JavaScript of a first load, as transferred (compressed). */
const BUDGET = 307_200;

// What the network carries: the service worker would answer from its cache.
test.use({ serviceWorkers: "block" });

/** Bytes of every script a cold load of `path` fetches, on the wire and unpacked. */
async function scriptBytes(page: Page, path: string) {
  // Nothing of the last page may still be arriving.
  await page.goto("about:blank");
  const session = await page.context().newCDPSession(page);
  await session.send("Network.clearBrowserCache");
  const scripts: Response[] = [];
  const collect = (response: Response) => {
    if (response.request().resourceType() === "script") scripts.push(response);
  };
  page.on("response", collect);
  await page.goto(path, { waitUntil: "networkidle" });
  // Not redirected elsewhere: these are this page's scripts.
  await expect(page).toHaveURL(path);
  page.off("response", collect);

  let transferred = 0;
  let unpacked = 0;
  for (const response of scripts) {
    const { responseBodySize } = await response.request().sizes();
    // A zero would mean a cache answered, and the total would mean nothing.
    expect(responseBodySize, response.url()).toBeGreaterThan(0);
    transferred += responseBodySize;
    unpacked += (await response.body()).length;
  }
  expect(scripts.length).toBeGreaterThan(0);
  const encodings = new Set(scripts.map((r) => r.headers()["content-encoding"] ?? "none"));
  console.log(
    `JS on ${path}: ${transferred} bytes transferred (${[...encodings].join(", ")}), ` +
      `${unpacked} uncompressed, ${scripts.length} scripts`,
  );
  return transferred;
}

test("jsBudgetLoginAndWorker", async ({ page }) => {
  const { worker } = await seedPilot();

  expect(await scriptBytes(page, "/login/")).toBeLessThanOrEqual(BUDGET);

  await page.getByLabel(hi.login.phone).fill(worker.phone);
  await page.getByLabel(hi.login.pin, { exact: true }).fill(worker.pin);
  await page.getByRole("button", { name: hi.login.submit }).click();
  await expect(page).toHaveURL("/worker/");

  expect(await scriptBytes(page, "/worker/")).toBeLessThanOrEqual(BUDGET);
  // Opened at a job site, perhaps on a slow network: the QR encoder is in its own chunk.
  expect(await scriptBytes(page, "/worker/passport/")).toBeLessThanOrEqual(BUDGET);
});

test("jsBudgetVerify", async ({ page }) => {
  // Public, and opened on a stranger's phone from a QR code: a cold first load.
  expect(await scriptBytes(page, "/verify/")).toBeLessThanOrEqual(BUDGET);
});
