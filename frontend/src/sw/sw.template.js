// The app's service worker: it saves the built app on the phone, so the app
// opens with no signal. scripts/build-sw.mjs writes out/sw.js from this file,
// putting two lines on top:
//   self.__PRECACHE  every built file, as [{ url, revision }]
//   CACHE            a name that changes whenever any of those files does
//
// Only the app's own files are touched. API and storage requests are never
// intercepted, and nothing is added to the cache after install.

const NAVIGATION_TIMEOUT_MS = 3_000;
const PRECACHED = new Set(self.__PRECACHE.map(({ url }) => url));

async function precache() {
  const cache = await caches.open(CACHE);
  // All or nothing: one missing or refused file fails the install, and the
  // previous version carries on.
  await cache.addAll(
    self.__PRECACHE.map(
      ({ url }) =>
        // Files under /_next/static/ are named after their content, so the copy
        // the page has just downloaded will do. Anything else is checked with
        // the server, never taken from the browser's cache unasked.
        new Request(url, { cache: url.startsWith("/_next/static/") ? "default" : "no-cache" }),
    ),
  );
}

self.addEventListener("install", (event) => {
  // A new version takes over at once rather than when every tab has closed,
  // which on a phone can be days away.
  event.waitUntil(precache().then(() => self.skipWaiting()));
});

async function takeOver() {
  const names = await caches.keys();
  await Promise.all(names.filter((name) => name !== CACHE).map((name) => caches.delete(name)));
  await self.clients.claim();
}

self.addEventListener("activate", (event) => {
  event.waitUntil(takeOver());
});

/** The saved copy, whatever query or headers this request has. */
async function saved(path) {
  const cache = await caches.open(CACHE);
  return cache.match(path, { ignoreVary: true });
}

// The server's page if it answers in time, else the saved one.
async function page(request, path) {
  const fallback = (await saved(path.endsWith("/") ? path : `${path}/`)) ?? (await saved("/"));
  if (!fallback) return fetch(request);
  let timer;
  const slow = new Promise((resolve) => {
    timer = setTimeout(resolve, NAVIGATION_TIMEOUT_MS, fallback);
  });
  return Promise.race([fetch(request).catch(() => fallback), slow]).finally(() => clearTimeout(timer));
}

self.addEventListener("fetch", (event) => {
  const { request } = event;
  if (request.method !== "GET") return;
  const url = new URL(request.url);
  // The API and photo storage are on other origins.
  if (url.origin !== self.location.origin) return;

  if (request.mode === "navigate") {
    event.respondWith(page(request, url.pathname));
  } else if (PRECACHED.has(url.pathname)) {
    event.respondWith(saved(url.pathname).then((response) => response ?? fetch(request)));
  }
});
