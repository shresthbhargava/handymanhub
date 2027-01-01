// Runs after `next build`: writes out/sw.js, the service worker template plus
// the list of files to save on the phone.
import { createHash } from "node:crypto";
import { readdir, readFile, writeFile } from "node:fs/promises";
import { join, relative, sep } from "node:path";
import { fileURLToPath } from "node:url";
import { marketingFontFiles, savedOffline } from "../src/sw/precacheFilter.js";
import { strategyFor } from "../src/sw/strategy.js";

const OUT = fileURLToPath(new URL("../out/", import.meta.url));
const TEMPLATE = fileURLToPath(new URL("../src/sw/sw.template.js", import.meta.url));

// Next's error pages. A host may serve them with status 404, which would fail
// the whole install, and nothing offline asks for them.
const ERROR_PAGE = /^(404\.html$|404\/|_not-found\/)/;

const sha256 = (data) => createHash("sha256").update(data).digest("hex");

// A page is saved under the address it is visited at: login/index.html is /login/.
const urlOf = (file) => `/${file.replace(/(^|\/)index\.html$/, "$1")}`.split("/").map(encodeURIComponent).join("/");

const built = (await readdir(OUT, { recursive: true, withFileTypes: true }))
  .filter((entry) => entry.isFile())
  .map((entry) => relative(OUT, join(entry.parentPath, entry.name)).split(sep).join("/"))
  .filter((file) => file !== "sw.js" && !ERROR_PAGE.test(file))
  .sort();

// The marketing pages, their photos and their fonts stay online-only (precacheFilter.js).
const stylesheets = await Promise.all(
  built.filter((file) => file.endsWith(".css")).map(async (file) => ({ file, css: await readFile(join(OUT, file), "utf8") })),
);
const marketingFonts = marketingFontFiles(stylesheets);
const files = built.filter((file) => savedOffline(file, marketingFonts));

// A check on the list itself: the app's pages and icons are in it, the marketing photos are not.
const listed = new Set(files);
for (const page of [
  "index.html",
  "login/index.html",
  "start/index.html",
  "worker/index.html",
  "manifest.webmanifest",
  "icon.svg",
  "icons/icon-192.png",
  "icons/icon-512.png",
  "icons/icon-maskable-512.png",
]) {
  if (!listed.has(page)) throw new Error(`sw.js: ${page} is missing from the files saved offline`);
}
const photos = files.filter((file) => file.startsWith("photos/"));
if (photos.length) throw new Error(`sw.js: marketing photos would be saved offline: ${photos.join(", ")}`);

const precache = await Promise.all(
  files.map(async (file) => ({ url: urlOf(file), revision: sha256(await readFile(join(OUT, file))) })),
);
const cache = `hunarsetu-${sha256(JSON.stringify(precache)).slice(0, 16)}`;

await writeFile(
  join(OUT, "sw.js"),
  [
    `self.__PRECACHE = ${JSON.stringify(precache)};\nconst CACHE = ${JSON.stringify(cache)};`,
    String(strategyFor),
    await readFile(TEMPLATE, "utf8"),
  ].join("\n\n"),
);
console.log(
  `sw.js: ${precache.length} files in ${cache}; ${built.length - files.length} marketing files left online-only, ${marketingFonts.size} of them fonts`,
);
