"use client";

import { useTranslations } from "next-intl";
import type { Role } from "@/lib/api/types";
import { AppHeader } from "./AppHeader";
import { RequireRole } from "./RequireRole";

type Props = { role: Role; title: "worker" | "mentor" | "assessor" | "admin" };

/** A role's home page, until the screens that belong on it are built. */
export function RoleHome({ role, title }: Props) {
  const t = useTranslations("home");
  return (
    <RequireRole role={role}>
      <AppHeader />
      <main>
        <h1>{t(title)}</h1>
      </main>
    </RequireRole>
  );
}
