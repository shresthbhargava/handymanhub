import { describe, expect, it } from "vitest";
import { strategyFor } from "./strategy.js";

const APP = "https://app.example.org";
const CHUNK = "/_next/static/chunks/x.js";
const PAYLOAD = "/worker/capture/__next.worker.capture.__PAGE__.txt";
const precached = new Set([CHUNK, PAYLOAD, "/worker/", "/manifest.webmanifest"]);

const get = (url: string, more: { method?: string; mode?: string; ranged?: boolean } = {}) =>
  strategyFor({ method: "GET", mode: "cors", ranged: false, url: new URL(url, APP), ...more }, APP, precached);

describe("strategyFor", () => {
  it("takes files named after their content from the cache", () => {
    expect(get(CHUNK)).toBe("cache-first");
  });

  it("asks the server first for files that keep their name from build to build", () => {
    expect(get(PAYLOAD)).toBe("network-first");
    expect(get(`${PAYLOAD}?_rsc=abc`)).toBe("network-first");
    expect(get("/worker/")).toBe("network-first");
    expect(get("/manifest.webmanifest")).toBe("network-first");
  });

  it("asks the server first for any page, saved or not", () => {
    expect(get("/worker/", { mode: "navigate" })).toBe("network-first");
    expect(get("/no-such-page/", { mode: "navigate" })).toBe("network-first");
  });

  it("leaves everything else alone", () => {
    expect(get("https://api.example.org/worker/")).toBe("passthrough");
    expect(get(`https://api.example.org${CHUNK}`, { mode: "navigate" })).toBe("passthrough");
    expect(get("/not-precached.json")).toBe("passthrough");
    expect(get(CHUNK, { method: "POST" })).toBe("passthrough");
    expect(get(CHUNK, { ranged: true })).toBe("passthrough");
  });
});
