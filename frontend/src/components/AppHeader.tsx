"use client";

import { useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import { useServices, useStoredSession } from "@/lib/services";
import { LanguageToggle } from "./LanguageToggle";

export function AppHeader() {
  const t = useTranslations("common");
  const router = useRouter();
  const { api } = useServices();
  const session = useStoredSession();

  async function logout() {
    // Resolves once this phone has forgotten the user, even with no signal.
    await api.logout();
    router.replace("/login/");
  }

  return (
    <header>
      <strong>{session?.name}</strong>
      <LanguageToggle />
      <button type="button" onClick={logout}>
        <span aria-hidden="true">🚪</span> {t("logout")}
      </button>
    </header>
  );
}
