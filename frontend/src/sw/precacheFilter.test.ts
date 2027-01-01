import { describe, expect, it } from "vitest";
import { marketingFontFiles, savedOffline } from "./precacheFilter.js";

const CSS = "_next/static/chunks/site.css";
const face = (family: string, file: string) =>
  `@font-face{font-family:${family};font-style:normal;font-weight:400;src:url(../media/${file})format("woff2")}`;

describe("marketingFontFiles", () => {
  it("findsTheFilesOnlyMarketingFontsUse", () => {
    const css = [
      face("IBM Plex Sans", "plex.woff2"),
      face('"Instrument Serif"', "serif.woff2"),
      face('"Baloo 2"', "baloo.woff2"),
      face("Mukta", "mukta.woff2"),
      "@font-face{font-family:IBM Plex Sans Fallback;src:local(Arial)}",
    ].join("");
    expect(marketingFontFiles([{ file: CSS, css }])).toEqual(
      new Set(["_next/static/media/plex.woff2", "_next/static/media/serif.woff2"]),
    );
  });

  it("keepsAFileTheAppsOwnFontsAlsoUse", () => {
    const css = face("IBM Plex Sans", "shared.woff2");
    const app = { file: "_next/static/chunks/app.css", css: face("Mukta", "shared.woff2") };
    expect(marketingFontFiles([{ file: CSS, css }, app])).toEqual(new Set());
  });
});

describe("savedOffline", () => {
  const fonts = new Set(["_next/static/media/plex.woff2"]);

  it("leavesTheMarketingPhotosPagesAndFontsOnline", () => {
    for (const file of [
      "photos/hero-hands-wiring.avif",
      "photos/trade-plumbing.webp",
      "og-card.png",
      "about/index.html",
      "faq/index.txt",
      "how-it-works/__next._tree.txt",
      "workers/index.html",
      "mentors/index.html",
      "customers/index.html",
      "_next/static/media/plex.woff2",
    ]) {
      expect(savedOffline(file, fonts), file).toBe(false);
    }
  });

  it("savesTheAppsPages", () => {
    for (const file of [
      "index.html",
      "index.txt",
      "login/index.html",
      "start/index.html",
      "worker/index.html",
      "worker/photos/index.html",
      "mentor/index.html",
      "customer/index.html",
      "verify/index.html",
      "manifest.webmanifest",
      "icons/icon-192.png",
      "icons/icon-maskable-512.png",
      // The tab icon on every page, the app's included.
      "icon.svg",
      "_next/static/media/mukta.woff2",
      "_next/static/chunks/site.css",
    ]) {
      expect(savedOffline(file, fonts), file).toBe(true);
    }
  });
});
