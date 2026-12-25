"use client";

import { useRouter } from "next/navigation";
import { useEffect, type ReactNode } from "react";
import type { Role } from "@/lib/api/types";
import { useStoredSession } from "@/lib/services";
import { Loading } from "./Loading";

/** Shows its children to this role only; anyone else is sent to "/". */
export function RequireRole({ role, children }: { role: Role; children: ReactNode }) {
  const router = useRouter();
  const session = useStoredSession();
  const allowed = session?.role === role;

  useEffect(() => {
    if (session !== undefined && !allowed) router.replace("/");
  }, [session, allowed, router]);

  return allowed ? children : <Loading />;
}
