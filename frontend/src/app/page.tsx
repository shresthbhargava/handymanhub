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
 * only customers, whose home this is while the marketplace is closed, stay.
 */
export default function Home() {
  const router = useRouter();
  const session = useStoredSession();
  const logout = useLogout();
  // Offline, the service worker answers an address with no page of its own
  // with this page (sw.template.js). It is not the homepage there: send the
  // visitor on, to log in or to their home.
  const elsewhere = useSyncExternalStore(noSubscription, () => window.location.pathname !== "/", () => false);
  // A customer's home is this page, unless the marketplace is open.
  const away = session && ROLE_HOME[session.role] !== "/";

  useEffect(() => {
    if (session === undefined) return;
    if (elsewhere) router.replace(session ? ROLE_HOME[session.role] : "/login/");
    else if (away) router.replace(ROLE_HOME[session.role]);
  }, [session, elsewhere, away, router]);

  // Shown while the stored session is read, so the exported page is the real
  // homepage. The installed app opens on /start/ instead, with no flash.
  if (elsewhere || away) return <Loading />;
  return <HomePage account={session ? { name: session.name, onLogout: logout } : undefined} />;
}
