"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import { useEffect, useRef, useState } from "react";
import { AppHeader } from "@/components/AppHeader";
import { Wording } from "@/components/admin/ConsentBlock";
import { useOnline } from "@/components/admin/useOnline";
import { Loading } from "@/components/Loading";
import { RequireRole } from "@/components/RequireRole";
import { useLocale } from "@/i18n/I18nProvider";
import { ApiError } from "@/lib/api/errors";
import type { ConsentText } from "@/lib/api/types";
import { problemsFrom } from "@/lib/onboarding";
import { useServices, useStoredSession } from "@/lib/services";
import { useIsOnline } from "@/lib/useIsOnline";

type Problem = "changed" | "askCoordinator" | "tryAgain" | "failed";

/** What to tell the worker. "failed" blames the connection, so only a network error gets it. */
function problemOf(e: unknown): Problem {
  if (!(e instanceof ApiError)) return "failed";
  if (problemsFrom(e).includes("consentStale")) return "changed";
  // Refused: trying again won't help, and only the coordinator can find out why.
  return e.status === 400 || e.status === 409 ? "askCoordinator" : "tryAgain";
}

/** The worker reads the current consent and agrees to it, or leaves it for later. */
export default function NewConsentPage() {
  return (
    <RequireRole role="WORKER">
      <AppHeader />
      <Signed />
    </RequireRole>
  );
}

function Signed() {
  const session = useStoredSession();
  return session ? <NewConsent userId={session.userId} /> : <Loading />;
}

function NewConsent({ userId }: { userId: number }) {
  const t = useTranslations("consent");
  const tCommon = useTranslations("common");
  const tResults = useTranslations("results");
  const tAdmin = useTranslations("admin");
  const { locale } = useLocale();
  const { api } = useServices();
  const router = useRouter();
  const online = useIsOnline();
  // Online only, and not kept on the phone: what is agreed to must be the current text.
  const consent = useOnline<ConsentText>(userId, `/api/v1/consent/current?lang=${locale}`);
  const [problem, setProblem] = useState<Problem | null>(null);
  const [sending, setSending] = useState(false);
  // State lags a double tap; this doesn't.
  const busy = useRef(false);
  const { data: wording, reload } = consent;

  useEffect(() => {
    window.addEventListener("online", reload);
    return () => window.removeEventListener("online", reload);
  }, [reload]);

  async function agree() {
    if (busy.current || !wording) return;
    busy.current = true;
    setSending(true);
    setProblem(null);
    try {
      await api.request(
        "POST",
        "/api/v1/me/consent",
        { version: wording.version, language: wording.language },
        { asUser: userId, timeoutMs: 30_000 },
      );
      router.push("/worker/");
      return;
    } catch (e) {
      console.warn("Could not record the consent", e);
      // The version moved while this page was open: the new text must be read first.
      const next = problemOf(e);
      setProblem(next);
      if (next === "changed") reload();
    }
    busy.current = false;
    setSending(false);
  }

  return (
    <main>
      <h1>{t("title")}</h1>
      {!online && (
        <p role="status">
          <span aria-hidden="true">📵</span> {tResults("offline")}
        </p>
      )}
      {wording ? (
        <Wording consent={wording} />
      ) : wording === null ? (
        online && (
          <>
            <p role="alert">
              <span aria-hidden="true">📵</span> {t("loadFailed")}
            </p>
            <button type="button" onClick={reload}>
              <span aria-hidden="true">🔁</span> {tAdmin("retry")}
            </button>
          </>
        )
      ) : (
        <p role="status">{tCommon("loading")}</p>
      )}
      {problem && (
        <p role="alert">
          <span aria-hidden="true">⚠️</span> {t(problem)}
        </p>
      )}
      <button type="button" className="primary" disabled={!online || !wording || sending} onClick={agree}>
        <span aria-hidden="true">✅</span> {t("agree")}
      </button>
      <Link href="/worker/" className="button">
        <span aria-hidden="true">🏠</span> {t("notNow")}
      </Link>
    </main>
  );
}
