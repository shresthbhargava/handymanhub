import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";

const manifest = JSON.parse(readFileSync(new URL("../../public/manifest.webmanifest", import.meta.url), "utf8"));

describe("manifest", () => {
  // The installed app opens on /start/, which only sends the user on: not the homepage.
  it("opensTheInstalledAppOnTheStartRoute", () => {
    expect(manifest.start_url).toBe("/start/");
    expect(manifest.scope).toBe("/");
  });
});
