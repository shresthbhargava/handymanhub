"use client";

import Link from "next/link";
import { useTranslations } from "next-intl";
import { useEffect, useState } from "react";
import { AppHeader } from "@/components/AppHeader";
import { Loading } from "@/components/Loading";
import { MyWork } from "@/components/MyWork";
import { OutboxStatus, useOutbox } from "@/components/OutboxStatus";
import { RequireRole } from "@/components/RequireRole";
import { useRatingsLink } from "@/components/ratings/useRatingsLink";
import { SkillCard } from "@/components/SkillCard";
import { buttonClass } from "@/components/ui/Button";
import { CalendarIcon, CameraIcon, DocumentIcon, PassportIcon, StarIcon, ToolboxIcon } from "@/components/ui/icons";
import { Notice } from "@/components/ui/Notice";
import { NavRow, ROWS, Screen, Title } from "@/components/ui/Screen";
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
  const ratingsLink = useRatingsLink();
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
    // On a wide screen the skill card stands beside the rest; on a phone it comes before my work.
    <Screen word="worker" className="lg:grid lg:max-w-5xl lg:grid-cols-[minmax(0,1fr)_minmax(0,24rem)] lg:content-start lg:gap-x-14">
      <Title>{t("greeting", { name })}</Title>
      {/* An offer only: capture below works whatever the consent version. */}
      {consentBehind && (
        <Link
          href="/worker/consent/"
          className="mt-5 flex min-h-12 items-center gap-3 rounded-md border-s-4 border-accent bg-surface py-2 ps-3 pe-4 font-semibold text-ink no-underline hover:underline"
        >
          <DocumentIcon className="size-6 shrink-0" />
          {tConsent("title")}
        </Link>
      )}
      {/* The one thing this screen is for. */}
      <Link href="/worker/capture/" className={`${buttonClass("primary")} mt-6 min-h-16 w-full gap-3 text-lg`}>
        <CameraIcon className="size-7 shrink-0" />
        {tCapture("title")}
      </Link>
      {items && <OutboxStatus items={items} activeId={activeId} taskName={taskName} />}
      {!items && unreadable && (
        <Notice tone="danger" role="alert" className="mt-6">
          {tOutbox("readFailed")}
        </Notice>
      )}
      {(bookingsEnabled() || passportsEnabled()) && (
        <nav className="mt-8">
          <ul className={ROWS}>
            {bookingsEnabled() && (
              <li>
                <NavRow href="/worker/bookings/" Icon={CalendarIcon}>
                  {tBookings("title")}
                </NavRow>
              </li>
            )}
            {bookingsEnabled() && (
              <li>
                <NavRow href="/worker/photos/" Icon={ToolboxIcon}>
                  {tJobPhotos("title")}
                </NavRow>
              </li>
            )}
            {bookingsEnabled() && (
              <li>
                <NavRow href="/worker/feedback/" Icon={StarIcon}>
                  {ratingsLink.workerHome}
                </NavRow>
              </li>
            )}
            {passportsEnabled() && (
              <li>
                <NavRow href="/worker/passport/" Icon={PassportIcon}>
                  {tPassport("title")}
                </NavRow>
              </li>
            )}
          </ul>
        </nav>
      )}
      <SkillCard card={card} className="lg:col-start-2 lg:row-span-6 lg:row-start-2 lg:mt-3 lg:self-start" />
      <MyWork work={work} taskName={taskName} />
    </Screen>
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
