"use client";

import Link from "next/link";
import { useTranslations } from "next-intl";
import { AppHeader } from "@/components/AppHeader";
import { RequireRole } from "@/components/RequireRole";

const SCREENS = [
  { href: "/admin/onboard/", icon: "➕", label: "onboard" },
  { href: "/admin/workers/", icon: "👷", label: "workers" },
] as const;

export default function AdminPage() {
  const t = useTranslations("admin");
  const tHome = useTranslations("home");
  return (
    <RequireRole role="ADMIN">
      <AppHeader />
      <main>
        <h1>{tHome("admin")}</h1>
        <nav className="menu">
          {SCREENS.map(({ href, icon, label }) => (
            <Link key={href} href={href} className="button">
              <span aria-hidden="true">{icon}</span> {t(label)}
            </Link>
          ))}
        </nav>
      </main>
    </RequireRole>
  );
}
