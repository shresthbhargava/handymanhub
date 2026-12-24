/**
 * How the service worker answers a request. scripts/build-sw.mjs copies this
 * function's source into sw.js, so it must use nothing from outside itself.
 *
 * @param {{ method: string, mode: string, url: URL, ranged: boolean }} request
 * @param {string} origin the app's own
 * @param {Set<string>} precached paths saved at install
 * @returns {"cache-first" | "network-first" | "passthrough"}
 */
export function strategyFor({ method, mode, url, ranged }, origin, precached) {
  // The API and photo storage are on other origins.
  if (method !== "GET" || ranged || url.origin !== origin) return "passthrough";
  if (mode === "navigate") return "network-first";
  if (!precached.has(url.pathname)) return "passthrough";
  // Only these are named after their content. Others, such as the pages' .txt
  // payloads, keep their name from build to build: a saved one may be out of date.
  return url.pathname.startsWith("/_next/static/") ? "cache-first" : "network-first";
}
