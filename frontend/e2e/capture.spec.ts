import { fileURLToPath } from "node:url";
import { expect, test, type Page } from "@playwright/test";
import type { MyEvidenceDto, QueueItemDto } from "../src/lib/api/types";
// Hindi is the default, so these are the strings a first visit shows.
import hi from "../src/i18n/messages/hi.json" with { type: "json" };
import { api, pinToken, seedPilot } from "./fixtures";

const asset = (name: string) => fileURLToPath(new URL(`./assets/${name}`, import.meta.url));
// 4000 × 3000, with EXIF that includes a GPS position.
const LARGE = asset("photo-4000x3000.jpg");
// Tiny, and each a different colour.
const SMALL = [1, 2, 3, 4].map((n) => asset(`small-${n}.jpg`));

// page.route misses some requests from a page the service worker controls: in about
// one run in twenty the app's calls went straight to the server. Off, as in mentor.spec.ts.
test.use({ serviceWorkers: "block" });

let pilot: Awaited<ReturnType<typeof seedPilot>>;

test.beforeEach(async () => {
  pilot = await seedPilot();
});

/** Logs the worker in and opens capture with this pilot's task picked. */
async function startCapture(page: Page) {
  await page.goto("/login/");
  await page.getByLabel(hi.login.phone).fill(pilot.worker.phone);
  await page.getByLabel(hi.login.pin, { exact: true }).fill(pilot.worker.pin);
  await page.getByRole("button", { name: hi.login.submit }).click();
  await expect(page).toHaveURL("/worker/");
  await page.goto("/worker/capture/");
  await page.getByRole("button", { name: pilot.task.nameHi }).click();
}

const addPhoto = (page: Page, path: string) => page.getByLabel(hi.capture.addPhoto).setInputFiles(path);
const thumbnails = (page: Page) => page.getByRole("img");
const save = (page: Page) => page.getByRole("button", { name: hi.capture.save });

async function captureAndSave(page: Page, photos: string[]) {
  await startCapture(page);
  for (const [i, path] of photos.entries()) {
    await addPhoto(page, path);
    await expect(thumbnails(page)).toHaveCount(i + 1);
  }
  await save(page).click();
  await expect(page).toHaveURL("/worker/");
}

/** The stage of every item in the phone's outbox. */
const outboxStages = (page: Page) =>
  page.evaluate(
    () =>
      new Promise<string[]>((resolve, reject) => {
        const open = indexedDB.open("hunarsetu");
        open.onerror = () => reject(open.error);
        open.onsuccess = () => {
          const all = open.result.transaction("outbox").objectStore("outbox").getAll();
          all.onsuccess = () => {
            open.result.close();
            resolve(all.result.map((item: { stage: string }) => item.stage));
          };
        };
      }),
  );

/** What the server holds for this pilot's task. */
async function serverEvidence(workerToken: string) {
  const all = await api<MyEvidenceDto[]>("GET", "/api/v1/me/evidence", undefined, workerToken);
  return all.filter((e) => e.taskId === pilot.task.id);
}

/** Waits for the one submitted item, then returns it as the supervising mentor sees it. */
async function queuedForMentor() {
  const workerToken = await pinToken(pilot.worker);
  const mine = () => serverEvidence(workerToken);
  await expect.poll(async () => (await mine()).map((e) => e.status), { timeout: 20_000 }).toEqual(["SUBMITTED"]);
  const [{ id }] = await mine();

  const mentorToken = await pinToken(pilot.mentors[0]);
  const queue = await api<QueueItemDto[]>("GET", "/api/v1/assessments/queue", undefined, mentorToken);
  const item = queue.find((q) => q.evidenceId === id);
  expect(item, "the item is in the supervising mentor's queue").toBeDefined();
  return item!;
}

/** Width and height from the JPEG's start-of-frame segment. */
function jpegSize(jpeg: Buffer) {
  let at = 2; // past the start-of-image marker
  while (at < jpeg.length) {
    const marker = jpeg[at + 1];
    // SOF0–SOF15, leaving out DHT (C4), JPG (C8) and DAC (CC).
    if (marker >= 0xc0 && marker <= 0xcf && ![0xc4, 0xc8, 0xcc].includes(marker)) {
      return { width: jpeg.readUInt16BE(at + 7), height: jpeg.readUInt16BE(at + 5) };
    }
    at += 2 + jpeg.readUInt16BE(at + 2);
  }
  throw new Error("No start-of-frame segment");
}

test("workerCapturesTwoPhotosAndTheServerHasOneSubmittedItem", async ({ page }) => {
  await captureAndSave(page, [LARGE, SMALL[0]]);

  const item = await queuedForMentor();
  expect(item.photoUrls).toHaveLength(2);
});

test("uploadedPhotoIsAtMost1600px", async ({ page }) => {
  await captureAndSave(page, [LARGE]);

  const item = await queuedForMentor();
  const response = await fetch(item.photoUrls[0]);
  expect(response.ok).toBe(true);
  const stored = Buffer.from(await response.arrayBuffer());

  expect(jpegSize(stored)).toEqual({ width: 1600, height: 1200 });
  expect(stored.length).toBeLessThanOrEqual(2_097_152);
  // Re-encoding dropped the camera's metadata, GPS position included.
  expect(stored.includes("Exif")).toBe(false);
});

test("fifthPhotoIsRefused", async ({ page }) => {
  await startCapture(page);
  for (const [i, path] of SMALL.entries()) {
    await addPhoto(page, path);
    await expect(thumbnails(page)).toHaveCount(i + 1);
  }

  await expect(page.getByLabel(hi.capture.addPhoto)).toBeDisabled();
  await expect(page.getByText(hi.capture.photoLimit)).toBeVisible();

  // Removing one makes room again.
  await page.getByRole("button", { name: hi.capture.removePhoto.replace("{number}", "1") }).click();
  await expect(thumbnails(page)).toHaveCount(3);
  await expect(page.getByLabel(hi.capture.addPhoto)).toBeEnabled();
});

// The server refuses the whole item at submit if two photos are the same.
test("theSamePhotoTwiceIsRefused", async ({ page }) => {
  await startCapture(page);
  await addPhoto(page, LARGE);
  await expect(thumbnails(page)).toHaveCount(1);

  await addPhoto(page, LARGE);

  await expect(page.getByRole("alert").filter({ hasText: hi.capture.errors.duplicate })).toBeVisible();
  await expect(thumbnails(page)).toHaveCount(1);
});

test("unreadablePhotoShowsAHindiMessage", async ({ page }) => {
  await startCapture(page);

  await page.getByLabel(hi.capture.addPhoto).setInputFiles({
    name: "broken.jpg",
    mimeType: "image/jpeg",
    buffer: Buffer.from("not a picture"),
  });

  await expect(page.getByRole("alert").filter({ hasText: hi.capture.errors.unreadable })).toBeVisible();
  await expect(thumbnails(page)).toHaveCount(0);
  await expect(save(page)).toBeDisabled();
});

test("savingWorksWithNoNetwork", async ({ page }) => {
  await startCapture(page);

  // Cut the page off from the API and storage, but not from its own files.
  // Requests are held, not failed, so the send finishes when they are let go.
  let reconnect = () => {};
  const reconnected = new Promise<void>((resolve) => (reconnect = resolve));
  for (const url of ["http://localhost:8081/**", "http://127.0.0.1:9000/**"]) {
    await page.route(url, async (route) => {
      await reconnected;
      await route.continue();
    });
  }

  await addPhoto(page, LARGE);
  await expect(thumbnails(page)).toHaveCount(1);
  await save(page).click();

  // The capture is committed to the phone while nothing can reach the server.
  await expect.poll(() => outboxStages(page)).toEqual(["DRAFT_PENDING"]);
  await expect(page).toHaveURL("/worker/");
  expect(await serverEvidence(await pinToken(pilot.worker))).toEqual([]);

  reconnect();

  await queuedForMentor();
  await expect.poll(() => outboxStages(page)).toEqual(["DONE"]);
});
