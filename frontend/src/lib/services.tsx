"use client";

import { useRouter } from "next/navigation";
import { createContext, useContext, useEffect, useState, type ReactNode } from "react";
import { API_BASE_URL, ApiClient } from "./api/client";
import type { Role } from "./api/types";
import { openDb } from "./db";
import { CUSTOMER_HOME } from "./customerHome";
import { marketplaceEnabled } from "./marketplaceEnabled";
import { Outbox } from "./outbox/outbox";
import { SessionStore, type Session } from "./session/session";

type Services = { api: ApiClient; session: SessionStore; outbox: Outbox };

const ServicesContext = createContext<Services | null>(null);

/**
 * Where each role starts. A customer's screens exist only where the marketplace
 * is open; on the pilot "/" tells them booking opens later. Read when used, so
 * that it follows the flag.
 */
export const ROLE_HOME: Record<Role, string> = {
  WORKER: "/worker/",
  MENTOR: "/mentor/",
  ASSESSOR: "/assessor/",
  ADMIN: "/admin/",
  get CUSTOMER() {
    return marketplaceEnabled() ? CUSTOMER_HOME : "/";
  },
};

export function ServicesProvider({ children }: { children: ReactNode }) {
  const router = useRouter();
  const [services] = useState<Services>(() => {
    const session = new SessionStore();
    const api = new ApiClient(API_BASE_URL, session);
    // openDb is passed unopened: there is no IndexedDB while the pages are prerendered.
    return { session, api, outbox: new Outbox(openDb, api) };
  });

  useEffect(() => services.api.onSessionLost(() => router.replace("/login/")), [services, router]);

  return <ServicesContext.Provider value={services}>{children}</ServicesContext.Provider>;
}

export function useServices(): Services {
  const services = useContext(ServicesContext);
  if (!services) throw new Error("useServices needs a ServicesProvider");
  return services;
}

/**
 * The signed-in user as stored on this phone, so it works offline:
 * undefined while loading, null when nobody is logged in.
 */
export function useStoredSession(): Session | null | undefined {
  const { session } = useServices();
  const [stored, setStored] = useState<Session | null>();

  useEffect(() => {
    let mounted = true;
    session
      .load()
      // Storage the browser won't open holds no session.
      .catch(() => null)
      .then((value) => {
        if (mounted) setStored(value);
      });
    return () => {
      mounted = false;
    };
  }, [session]);

  return stored;
}
