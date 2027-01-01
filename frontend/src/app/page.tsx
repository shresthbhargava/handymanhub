"use client";

import { useRouter } from "next/navigation";
import { useEffect, useSyncExternalStore } from "react";
import { useLogout } from "@/components/AppHeader";
import { Loading } from "@/components/Loading";
import { ROLE_HOME, useStoredSession } from "@/lib/services";
import { HomePage } from "./HomePage";

const noSubscription = () => () => {};

/**
 * The public homepage. Someone signed in goes to their own home, as before;
 * only customers, whose home this is, stay.
 */
export default function Home() {
  const router = useRouter();
  const session = useStoredSession();
  const logout = useLogout();
  // Offline, the service worker answers an address with no page of its own
  // with this page (sw.template.js). It is not the homepage there: send the
  // visitor on, to log in or to their home.
  const elsewhere = useSyncExternalStore(noSubscription, () => window.location.pathname !== "/", () => false);
  const away = session && session.role !== "CUSTOMER";

  useEffect(() => {
    if (session === undefined) return;
    if (elsewhere) router.replace(session ? ROLE_HOME[session.role] : "/login/");
    else if (away) router.replace(ROLE_HOME[session.role]);
  }, [session, elsewhere, away, router]);

  // Until the stored session is read, nobody sees the marketing page: a
  // signed-in user would see it flash before going to their home.
  if (session === undefined || elsewhere || away) return <Loading />;
  return <HomePage account={session ? { name: session.name, onLogout: logout } : undefined} />;
}
