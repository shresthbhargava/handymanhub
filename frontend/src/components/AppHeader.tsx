"use client";

import { useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import { isUnsent } from "@/lib/outbox/outbox";
import { clearNotice } from "@/lib/review";
import { useServices, useStoredSession } from "@/lib/services";
import { LanguageToggle } from "./LanguageToggle";
import { Button, compactButtonClass } from "./ui/Button";
import { LogoutIcon } from "./ui/icons";
import { Wordmark } from "./ui/PageShell";

/** Logs out, first asking if unsent work would wait on the phone. */
export function useLogout() {
  const tOutbox = useTranslations("outbox");
  const router = useRouter();
  const { api, session: store, outbox } = useServices();

  return async function logout() {
    // Unsent work stays on the phone, but only this user's next login sends it.
    const userId = (await store.load().catch(() => null))?.userId;
    const items = userId === undefined ? [] : await outbox.list(userId).catch(() => []);
    if (items.some(isUnsent) && !window.confirm(tOutbox("unsentWarning"))) return;
    // Resolves once this phone has forgotten the user, even with no signal.
    await api.logout();
    clearNotice();
    router.replace("/login/");
  };
}

/** The signed-in screens' bar: the name, who is logged in, the language, and logging out. */
export function AppHeader() {
  const t = useTranslations("common");
  const tLanding = useTranslations("landing");
  const logout = useLogout();
  const session = useStoredSession();

  return (
    <header data-screen-band="" className="ds band-dark band-top bg-page">
      <div className="mx-auto flex max-w-5xl flex-wrap items-center gap-x-1 px-3 py-1 sm:gap-x-2 sm:px-5">
        <span className="me-auto">
          <Wordmark small />
        </span>
        {/* A phone may be shared: who is logged in stays on screen, on its own line on a phone. */}
        {session && (
          <p className="max-sm:order-last max-sm:w-full max-sm:px-1 max-sm:pb-1.5 text-sm text-muted wrap-break-word sm:me-2">
            {tLanding("signedInAs", { name: session.name })}
          </p>
        )}
        <LanguageToggle className={compactButtonClass("quiet")} />
        <Button variant="secondary" size="compact" onClick={logout}>
          <LogoutIcon className="size-5 shrink-0" />
          {t("logout")}
        </Button>
      </div>
    </header>
  );
}
