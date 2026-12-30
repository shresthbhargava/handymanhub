import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { expect, test, type Page } from "@playwright/test";
// Hindi is the default, so these are the strings a first visit shows.
import hi from "../src/i18n/messages/hi.json" with { type: "json" };
import { api, assess, pinToken, seedPilot, submitEvidence } from "./fixtures";

const PHOTO = fileURLToPath(new URL("./assets/small-1.jpg", import.meta.url));

let pilot: Awaited<ReturnType<typeof seedPilot>>;
let passport: { token: string; pid: string };

// One item that counts (both assigned mentors approved it), then a passport
// issued through the API as the worker's phone would ask for it.
test.beforeEach(async () => {
  pilot = await seedPilot();
  const id = await submitEvidence(pilot, readFileSync(PHOTO));
  await assess(pilot.mentors[0], id, { decision: "APPROVED", rating: 4 });
  await assess(pilot.mentors[1], id, { decision: "APPROVED", rating: 4 });
  passport = await api("POST", "/api/v1/me/passport", { name: "FULL" }, await pinToken(pilot.worker));
});

// "Not genuine" is an alert; every other result a region named by its title.
const result = (page: Page, state: keyof typeof hi.verify.state) =>
  page.getByRole(state === "not_genuine" ? "alert" : "region", { name: hi.verify.state[state].title });

/** The token with one count raised and re-encoded: same signature, other bytes. */
function tampered(token: string) {
  const [header, payload, signature] = token.split(".");
  const claims = JSON.parse(Buffer.from(payload, "base64url").toString("utf8"));
  claims.trades[0].items += 10;
  return [header, Buffer.from(JSON.stringify(claims)).toString("base64url"), signature].join(".");
}

test("anIssuedPassportIsGenuineAndCurrentWithItsCounts", async ({ page }) => {
  await page.goto(`/verify/#${passport.token}`);

  const current = result(page, "current");
  await expect(current).toBeVisible();
  await expect(current.getByText(pilot.worker.name)).toBeVisible();
  const trade = current.getByRole("listitem").filter({ has: page.getByRole("heading", { name: pilot.trade.nameHi }) });
  await expect(trade.getByText(hi.verify.items.replace("{count}", "1"))).toBeVisible();
  await expect(trade.getByText(hi.verify.mentors.replace("{count}", "2"))).toBeVisible();
  await expect(page.getByText(hi.score.experimental)).toBeVisible();
  await expect(page.getByText(hi.verify.offlineNote)).toBeVisible();
});

test("aTamperedPassportIsNotGenuine", async ({ page }) => {
  await page.goto(`/verify/#${tampered(passport.token)}`);

  await expect(result(page, "not_genuine")).toBeVisible();
  await expect(page.getByText(pilot.worker.name)).toHaveCount(0);
});

test("aPassportPastedIntoThePageIsChecked", async ({ page }) => {
  await page.goto("/verify/");
  await expect(page.getByText(hi.verify.noToken)).toBeVisible();

  await page.getByLabel(hi.verify.paste.label).fill(`http://localhost:3000/verify/#${passport.token}`);
  await page.getByRole("button", { name: hi.verify.paste.submit }).click();

  await expect(result(page, "current")).toBeVisible();
});

test("aRevokedPassportIsGenuineButNoLongerCurrent", async ({ page }) => {
  const response = await fetch("http://localhost:8081/api/v1/me/passport/revoke", {
    method: "POST",
    headers: { Authorization: `Bearer ${await pinToken(pilot.worker)}` },
  });
  expect(response.status).toBe(204);

  await page.goto(`/verify/#${passport.token}`);

  await expect(result(page, "not_current")).toBeVisible();
});
