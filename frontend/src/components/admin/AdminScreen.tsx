"use client";

import { useTranslations } from "next-intl";
import type { ReactNode } from "react";
import { AppHeader } from "@/components/AppHeader";
import { Loading } from "@/components/Loading";
import { RequireRole } from "@/components/RequireRole";
import { BackLink, Screen, Title } from "@/components/ui/Screen";
import type { ScreenWordKey } from "@/components/ui/ScreenWord";
import { useStoredSession } from "@/lib/services";

type Props = {
  title: "onboard" | "workers" | "catalogue" | "testLists" | "export" | "competency" | "report";
  /** Where the way back goes: the admin's home unless said. */
  back?: { href: string; label: "back" | "backToWorkers" };
  /** A screen with a table or long lists: wider on a wide screen. */
  wide?: boolean;
  children: (userId: number) => ReactNode;
};

const HOME = { href: "/admin/", label: "back" } as const;

/** The faint word behind each of the admin's screens. */
const WORD: Record<Props["title"], ScreenWordKey> = {
  onboard: "adminOnboard",
  workers: "adminWorkers",
  catalogue: "adminCatalogue",
  testLists: "adminTestLists",
  export: "adminExport",
  competency: "adminCompetency",
  report: "adminReport",
};

/** The frame of one of the admin's screens: admin only, with the way back. */
export function AdminScreen({ title, back = HOME, wide = false, children }: Props) {
  const t = useTranslations("admin");
  const session = useStoredSession();
  return (
    <RequireRole role="ADMIN">
      <AppHeader />
      {session ? (
        <Screen word={WORD[title]} wide={wide}>
          <BackLink href={back.href}>{t(back.label)}</BackLink>
          <Title>{t(title)}</Title>
          {children(session.userId)}
        </Screen>
      ) : (
        <Loading />
      )}
    </RequireRole>
  );
}
