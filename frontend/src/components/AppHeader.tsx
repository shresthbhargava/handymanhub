"use client";

import { useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import { isUnsent } from "@/lib/outbox/outbox";
import { clearNotice } from "@/lib/review";
import { useServices, useStoredSession } from "@/lib/services";
import { LanguageToggle } from "./LanguageToggle";

export function AppHeader() {
  const t = useTranslations("common");
  const tOutbox = useTranslations("outbox");
  const router = useRouter();
  const { api, session: store, outbox } = useServices();
  const session = useStoredSession();

  async function logout() {
    // Unsent work stays on the phone, but only this user's next login sends it.
    const userId = (await store.load().catch(() => null))?.userId;
    const items = userId === undefined ? [] : await outbox.list(userId).catch(() => []);
    if (items.some(isUnsent) && !window.confirm(tOutbox("unsentWarning"))) return;
    // Resolves once this phone has forgotten the user, even with no signal.
    await api.logout();
    clearNotice();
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
