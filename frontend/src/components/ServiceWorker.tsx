"use client";

import { useEffect } from "react";

/** Installs the service worker that lets the app open offline. Built app only. */
export function ServiceWorker() {
  useEffect(() => {
    // `next build` writes sw.js; `next dev` has none, and would be hidden by one.
    if (process.env.NODE_ENV !== "production") return;
    navigator.serviceWorker
      ?.register("/sw.js")
      ?.catch((e) => console.warn("The app will not open offline", e));
  }, []);

  return null;
}
