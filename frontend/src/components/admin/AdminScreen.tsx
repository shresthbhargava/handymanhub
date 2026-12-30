"use client";

import Link from "next/link";
import { useTranslations } from "next-intl";
import type { ReactNode } from "react";
import { AppHeader } from "@/components/AppHeader";
import { Loading } from "@/components/Loading";
import { RequireRole } from "@/components/RequireRole";
import { useStoredSession } from "@/lib/services";

type Props = {
  title: "onboard" | "workers" | "catalogue" | "testLists" | "export" | "competency" | "report";
  /** Where the way back goes: the admin's home unless said. */
  back?: { href: string; label: "back" | "backToWorkers" };
  children: (userId: number) => ReactNode;
};

const HOME = { href: "/admin/", label: "back" } as const;

/** The frame of one of the admin's screens: admin only, with the way back. */
export function AdminScreen({ title, back = HOME, children }: Props) {
  const t = useTranslations("admin");
  const session = useStoredSession();
  return (
    <RequireRole role="ADMIN">
      <AppHeader />
      {session ? (
        <main>
          <Link href={back.href} className="button">
            <span aria-hidden="true">⬅️</span> {t(back.label)}
          </Link>
          <h1>{t(title)}</h1>
          {children(session.userId)}
        </main>
      ) : (
        <Loading />
      )}
    </RequireRole>
  );
}
