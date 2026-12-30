"use client";

import { useEffect } from "react";

/** Pages a visitor opens without the app: no service worker is installed from them. */
const PUBLIC_PAGES = ["/verify"];

/**
 * Installs the service worker that lets the app open offline. Built app only,
 * and not from /verify/: checking someone's passport installs nothing.
 */
export function ServiceWorker() {
  useEffect(() => {
    // `next build` writes sw.js; `next dev` has none, and would be hidden by one.
    if (process.env.NODE_ENV !== "production") return;
    const path = window.location.pathname;
    if (PUBLIC_PAGES.some((page) => path === page || path.startsWith(`${page}/`))) return;
    const container = navigator.serviceWorker;
    if (!container) return;
    container.register("/sw.js").catch((e) => console.warn("The app will not open offline", e));
    // A page that was on its way while the worker took over is not answered for
    // by it, not even offline, until it is opened again: ask the worker for it.
    void container.ready.then((registration) => {
      if (!container.controller) registration.active?.postMessage("claim");
    });
  }, []);

  return null;
}
