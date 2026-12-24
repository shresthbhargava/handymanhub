"use client";

import { useEffect } from "react";

/** Installs the service worker that lets the app open offline. Built app only. */
export function ServiceWorker() {
  useEffect(() => {
    // `next build` writes sw.js; `next dev` has none, and would be hidden by one.
    if (process.env.NODE_ENV !== "production") return;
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
