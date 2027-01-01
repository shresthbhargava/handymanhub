"use client";

import Link from "next/link";
import { useTranslations } from "next-intl";
import { useEffect, useState } from "react";
import { AppHeader } from "@/components/AppHeader";
import { Loading } from "@/components/Loading";
import { MyWork } from "@/components/MyWork";
import { OutboxStatus, useOutbox } from "@/components/OutboxStatus";
import { RequireRole } from "@/components/RequireRole";
import { SkillCard } from "@/components/SkillCard";
import { applyPreferredLanguage, useLocale } from "@/i18n/I18nProvider";
import type { MyConsent, MyEvidenceDto, MyProfile, SkillCardDto } from "@/lib/api/types";
import { bookingsEnabled } from "@/lib/bookingsEnabled";
import { passportsEnabled } from "@/lib/passport/enabled";
import { useServices, useStoredSession } from "@/lib/services";
import type { Session } from "@/lib/session/session";
import { loadTaskCatalogue, type CatalogueTask } from "@/lib/tasks";
import { useIsOnline } from "@/lib/useIsOnline";
import { useSaved } from "@/lib/useSaved";

export default function WorkerPage() {
  return (
    <RequireRole role="WORKER">
      <AppHeader />
      <WorkerHome />
    </RequireRole>
  );
}

function WorkerHome() {
  const session = useStoredSession();
  return session ? <Home session={session} /> : <Loading />;
}

function Home({ session: { userId, name } }: { session: Session }) {
  const t = useTranslations("home");
  const tCapture = useTranslations("capture");
  const tResults = useTranslations("results");
  const tOutbox = useTranslations("outbox");
  const tPassport = useTranslations("passport");
  const tBookings = useTranslations("bookings");
  const tJobPhotos = useTranslations("jobPhotos");
  const tConsent = useTranslations("consent");
  const { locale } = useLocale();
  const { api } = useServices();
  const { items, activeId, unreadable } = useOutbox(userId);
  // Something newly sent changes what the server has to say. With no outbox to
  // read, the card and results are still asked for.
  const sent = items?.filter((item) => item.stage === "DONE").length ?? (unreadable ? -1 : undefined);
  const card = useSaved<SkillCardDto>(userId, "/api/v1/me/skill-card", sent);
  const work = useSaved<MyEvidenceDto[]>(userId, "/api/v1/me/evidence", sent);
  const [tasks, setTasks] = useState<CatalogueTask[]>([]);
  const consentBehind = useConsentBehind(userId);

  useEffect(() => {
    // Asks the browser not to evict the outbox when space runs low. It may refuse.
    try {
      navigator.storage?.persist?.().catch(() => {});
    } catch {
      // Nothing depends on it.
    }
  }, []);

  useEffect(() => {
    let current = true;
    api.request<MyProfile>("GET", "/api/v1/me/profile", undefined, { asUser: userId, timeoutMs: 30_000 }).then(
      (profile) => current && applyPreferredLanguage(profile.preferredLanguage),
      (e) => console.warn("Could not load the profile", e),
    );
    loadTaskCatalogue(api).then((catalogue) => {
      if (current && catalogue) setTasks(catalogue.tasks);
    });
    return () => {
      current = false;
    };
  }, [api, userId]);

  function taskName(taskId: number) {
    const task = tasks.find((each) => each.id === taskId);
    if (!task) return tResults("unknownTask");
    return locale === "hi" ? task.nameHi : task.nameEn;
  }

  return (
    <main>
      <h1>{t("greeting", { name })}</h1>
      {/* An offer only: capture below works whatever the consent version. */}
      {consentBehind && (
        <p>
          <Link href="/worker/consent/" className="button">
            <span aria-hidden="true">📄</span> {tConsent("title")}
          </Link>
        </p>
      )}
      <SkillCard card={card} />
      <Link href="/worker/capture/" className="button primary">
        <span aria-hidden="true">📷</span> {tCapture("title")}
      </Link>
      {bookingsEnabled() && (
        <Link href="/worker/bookings/" className="button">
          <span aria-hidden="true">📅</span> {tBookings("title")}
        </Link>
      )}
      {bookingsEnabled() && (
        <Link href="/worker/photos/" className="button">
          <span aria-hidden="true">🧰</span> {tJobPhotos("title")}
        </Link>
      )}
      {passportsEnabled() && (
        <Link href="/worker/passport/" className="button">
          <span aria-hidden="true">🪪</span> {tPassport("title")}
        </Link>
      )}
      {items && <OutboxStatus items={items} activeId={activeId} taskName={taskName} />}
      {!items && unreadable && (
        <p role="alert">
          <span aria-hidden="true">⚠️</span> {tOutbox("readFailed")}
        </p>
      )}
      <MyWork work={work} taskName={taskName} />
    </main>
  );
}

/**
 * Whether there is a newer consent for this worker to read. Asked afresh, never
 * kept on the phone: the page it leads to is online only.
 */
function useConsentBehind(userId: number) {
  const { api } = useServices();
  const online = useIsOnline();
  const [behind, setBehind] = useState(false);

  useEffect(() => {
    let current = true;
    api.request<MyConsent>("GET", "/api/v1/me/consent", undefined, { asUser: userId, timeoutMs: 30_000 }).then(
      // With no active consent there is nothing to replace: the server would refuse.
      (consent) => current && setBehind(!consent.upToDate && consent.activeVersion !== null),
      (e) => console.warn("Could not check the consent version", e),
    );
    return () => {
      current = false;
    };
  }, [api, userId, online]);

  return behind;
}
