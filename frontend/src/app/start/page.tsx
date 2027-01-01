"use client";

import { useRouter } from "next/navigation";
import { useEffect } from "react";
import { Loading } from "@/components/Loading";
import { ROLE_HOME, useStoredSession } from "@/lib/services";

/**
 * Where the installed app opens (the manifest's start_url). It only sends the
 * user on, to their home or to log in, so the app never opens on the homepage.
 */
export default function StartPage() {
  const router = useRouter();
  const session = useStoredSession();

  useEffect(() => {
    if (session === undefined) return;
    router.replace(session ? ROLE_HOME[session.role] : "/login/");
  }, [session, router]);

  return <Loading />;
}
