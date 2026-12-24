// The app's service worker: it saves the built app on the phone, so the app
// opens with no signal. scripts/build-sw.mjs writes out/sw.js from this file,
// putting on top of it:
//   self.__PRECACHE  every built file, as [{ url, revision }]
//   CACHE            a name that changes whenever any of those files does
//   strategyFor      from strategy.js
//
// Only the app's own files are touched. API and storage requests are never
// intercepted, and nothing is added to the cache after install.

const NETWORK_TIMEOUT_MS = 3_000;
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

// clients.claim() above passes by a page that was asked for before this worker
// was active but arrived after the claim: nothing would ever answer for it.
// Such a page asks to be taken over once it has loaded (ServiceWorker.tsx).
self.addEventListener("message", (event) => {
  if (event.data === "claim") event.waitUntil(self.clients.claim());
});

/** The saved copy, whatever query or headers this request has. */
async function saved(path) {
  const cache = await caches.open(CACHE);
  return cache.match(path, { ignoreVary: true });
}

// The server's answer if it comes in time and is no server error, else the saved one.
async function networkFirst(request, fallback) {
  if (!fallback) return fetch(request);
  let timer;
  const slow = new Promise((resolve) => {
    timer = setTimeout(resolve, NETWORK_TIMEOUT_MS, fallback);
  });
  const answer = fetch(request).then(
    (response) => (response.status >= 500 ? fallback : response),
    () => fallback,
  );
  return Promise.race([answer, slow]).finally(() => clearTimeout(timer));
}

/** The saved page for this address, or failing that the start page. */
async function savedPage(path) {
  return (await saved(path.endsWith("/") ? path : `${path}/`)) ?? (await saved("/"));
}

self.addEventListener("fetch", (event) => {
  const { request } = event;
  const url = new URL(request.url);
  const { method, mode } = request;
  const ranged = request.headers.has("range");
  const strategy = strategyFor({ method, mode, url, ranged }, self.location.origin, PRECACHED);

  if (strategy === "cache-first") {
    event.respondWith(saved(url.pathname).then((response) => response ?? fetch(request)));
  } else if (strategy === "network-first") {
    const fallback = mode === "navigate" ? savedPage(url.pathname) : saved(url.pathname);
    event.respondWith(fallback.then((response) => networkFirst(request, response)));
  }
});
