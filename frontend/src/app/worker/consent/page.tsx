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
import { Button, buttonClass } from "@/components/ui/Button";
import { CheckIcon, RetryIcon } from "@/components/ui/icons";
import { Notice } from "@/components/ui/Notice";
import { BackLink, Screen, Title } from "@/components/ui/Screen";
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
    <Screen word="consent">
      <BackLink href="/worker/">{tCommon("backHome")}</BackLink>
      <Title>{t("title")}</Title>
      {!online && (
        <Notice tone="offline" role="status" className="mt-5">
          {tResults("offline")}
        </Notice>
      )}
      {wording ? (
        <Wording consent={wording} className="mt-5" />
      ) : wording === null ? (
        online && (
          <>
            <Notice tone="offline" role="alert" className="mt-5">
              {t("loadFailed")}
            </Notice>
            <Button variant="secondary" onClick={reload} className="mt-4">
              <RetryIcon className="size-5 shrink-0" />
              {tAdmin("retry")}
            </Button>
          </>
        )
      ) : (
        <p role="status" className="mt-5 text-muted">
          {tCommon("loading")}
        </p>
      )}
      {problem && (
        <Notice tone="danger" role="alert" className="mt-5">
          {t(problem)}
        </Notice>
      )}
      <div className="mt-6 grid gap-3 sm:grid-cols-2">
        <Button variant="primary" disabled={!online || !wording || sending} onClick={agree} className="text-lg">
          <CheckIcon className="size-5 shrink-0" />
          {t("agree")}
        </Button>
        <Link href="/worker/" className={buttonClass("secondary")}>
          {t("notNow")}
        </Link>
      </div>
    </Screen>
  );
}
