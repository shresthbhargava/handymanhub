"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useTranslations } from "next-intl";
import { Suspense, useEffect, useRef, useState } from "react";
import { AppHeader } from "@/components/AppHeader";
import { ExperimentalLabel } from "@/components/ExperimentalLabel";
import { Loading } from "@/components/Loading";
import { useOutbox } from "@/components/OutboxStatus";
import { RequireRole } from "@/components/RequireRole";
import { ReviewPhotos } from "@/components/ReviewPhotos";
import { useLocale } from "@/i18n/I18nProvider";
import type { Decision, QueueItemDto } from "@/lib/api/types";
import {
  cachedItem,
  fetchQueue,
  forgetItem,
  MAX_COMMENT_LENGTH,
  needsComment,
  needsRating,
  parseRubric,
  problemsOf,
  requestOf,
  returnNotice,
  sendProblem,
  setNotice,
  type Notice,
  type ReviewDraft,
} from "@/lib/review";
import { useServices, useStoredSession } from "@/lib/services";
import { useDateTime } from "@/lib/useDateTime";

export default function ReviewPage() {
  return (
    <RequireRole role="MENTOR">
      <AppHeader />
      {/* A static export knows the query string only in the browser. */}
      <Suspense fallback={<Loading />}>
        <Review />
      </Suspense>
    </RequireRole>
  );
}

function Review() {
  const id = useSearchParams().get("id") ?? "";
  const session = useStoredSession();
  // Keyed, so that nothing entered for one item is left for the next.
  return session ? <Item key={id} userId={session.userId} evidenceId={id} /> : <Loading />;
}

function BackToQueue({ disabled }: { disabled: boolean }) {
  const t = useTranslations("mentor");
  // A link can't be disabled.
  if (disabled) {
    return (
      <button type="button" className="back" disabled>
        <span aria-hidden="true">⬅️</span> {t("back")}
      </button>
    );
  }
  return (
    <Link href="/mentor/" className="button">
      <span aria-hidden="true">⬅️</span> {t("back")}
    </Link>
  );
}

/** The item from the queue already fetched, or from a fresh one. */
function Item({ userId, evidenceId }: { userId: number; evidenceId: string }) {
  const t = useTranslations("mentor");
  const { api } = useServices();
  // Assisted captures keep being sent while the mentor reviews.
  useOutbox(userId);
  // undefined while loading; null when the queue couldn't be loaded.
  const [item, setItem] = useState<QueueItemDto | "missing" | null | undefined>(() => cachedItem(userId, evidenceId));
  const [attempt, setAttempt] = useState(0);
  const [sending, setSending] = useState(false);
  const loaded = item !== undefined;

  useEffect(() => {
    if (loaded) return;
    let current = true;
    fetchQueue(api, userId).then(
      () => current && setItem(cachedItem(userId, evidenceId) ?? "missing"),
      (e) => {
        console.warn("Could not load the queue", e);
        if (current) setItem(null);
      },
    );
    return () => {
      current = false;
    };
  }, [api, userId, evidenceId, loaded, attempt]);

  if (item === undefined) return <Loading />;

  return (
    <main>
      <BackToQueue disabled={sending} />
      {item === null ? (
        <>
          <p role="alert">
            <span aria-hidden="true">📵</span> {t("queueOffline")}
          </p>
          <button
            type="button"
            onClick={() => {
              setItem(undefined);
              setAttempt((n) => n + 1);
            }}
          >
            <span aria-hidden="true">🔁</span> {t("retry")}
          </button>
        </>
      ) : item === "missing" ? (
        <p role="alert">{t("missing")}</p>
      ) : (
        <ReviewForm userId={userId} item={item} sending={sending} setSending={setSending} />
      )}
    </main>
  );
}

const DECISIONS: { value: Decision; icon: string; label: "approve" | "needsMore" | "reject" }[] = [
  { value: "APPROVED", icon: "✅", label: "approve" },
  { value: "NEEDS_MORE", icon: "✋", label: "needsMore" },
  { value: "REJECTED", icon: "❌", label: "reject" },
];

const EMPTY: ReviewDraft = { decision: null, rating: null, confidence: null, comment: "", checks: {} };

type FormProps = {
  userId: number;
  item: QueueItemDto;
  sending: boolean;
  setSending: (sending: boolean) => void;
};

function ReviewForm({ userId, item, sending, setSending }: FormProps) {
  const t = useTranslations("mentor");
  const router = useRouter();
  const { locale } = useLocale();
  const { api } = useServices();
  const dateTime = useDateTime();
  const [draft, setDraft] = useState(EMPTY);
  // What the last tap on Send found wrong; cleared by the next change.
  const [problems, setProblems] = useState<ReturnType<typeof sendProblem>[]>([]);
  // State lags a double tap; this doesn't.
  const sendingNow = useRef(false);
  const rubric = parseRubric(item.task.rubricJson);
  // The phone's back button can leave this screen while a decision is on its way.
  const mounted = useRef(false);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);

  function change(changes: Partial<ReviewDraft>) {
    setProblems([]);
    setDraft((current) => ({ ...current, ...changes }));
  }

  async function freshPhotos() {
    await fetchQueue(api, userId);
    return cachedItem(userId, item.evidenceId)?.photoUrls ?? null;
  }

  /** The item is finished with. The queue says how, wherever the mentor has got to. */
  function finish(notice: Notice) {
    forgetItem(item.evidenceId);
    setNotice(userId, notice);
    if (mounted.current) router.replace("/mentor/");
  }

  async function send() {
    if (sendingNow.current) return;
    const found = problemsOf(draft);
    setProblems(found);
    if (found.length > 0) return;
    sendingNow.current = true;
    setSending(true);
    try {
      await api.request("POST", `/api/v1/evidence/${item.evidenceId}/assessments`, requestOf(draft, rubric), {
        asUser: userId,
        timeoutMs: 30_000,
      });
    } catch (e) {
      console.warn("Could not send the assessment", e);
      const notice = returnNotice(e);
      if (notice) return finish(notice);
      // Nobody is left to read it here.
      if (!mounted.current) return setNotice(userId, "notSent");
      setProblems([sendProblem(e)]);
      sendingNow.current = false;
      setSending(false);
      return;
    }
    finish("sent");
  }

  const scale = (field: "rating" | "confidence", icon: string) => (
    <fieldset className="scale" disabled={sending}>
      <legend>{t(field)}</legend>
      {[1, 2, 3, 4, 5].map((value) => (
        <button key={value} type="button" aria-pressed={draft[field] === value} onClick={() => change({ [field]: value })}>
          <span aria-hidden="true">{icon}</span> {value}
        </button>
      ))}
    </fieldset>
  );

  return (
    <>
      <h1>{locale === "hi" ? item.task.nameHi : item.task.nameEn}</h1>
      {item.captureMode === "ASSISTED" && (
        <p>
          <span className="badge">
            <span aria-hidden="true">🤝</span> {t("assisted")}
          </span>
        </p>
      )}
      <p>
        {t("deviceTime", { time: item.deviceCapturedAt ? dateTime(item.deviceCapturedAt) : t("timeUnknown") })}
        <br />
        {t("serverTime", { time: dateTime(item.serverReceivedAt) })}
      </p>

      <h2>{t("photos")}</h2>
      <ReviewPhotos urls={item.photoUrls} refresh={freshPhotos} />

      <h2>{t("note")}</h2>
      {item.note ? <blockquote>{item.note}</blockquote> : <p>{t("noNote")}</p>}

      {rubric.length > 0 && (
        <fieldset className="checklist" disabled={sending}>
          <legend>{t("checklist")}</legend>
          {rubric.map((each) => (
            <label key={each.id}>
              <input
                type="checkbox"
                checked={draft.checks[each.id] === true}
                onChange={(e) => change({ checks: { ...draft.checks, [each.id]: e.target.checked } })}
              />
              {locale === "hi" ? each.textHi : each.textEn}
            </label>
          ))}
        </fieldset>
      )}

      <fieldset className="decisions" disabled={sending}>
        <legend>{t("decision")}</legend>
        {DECISIONS.map(({ value, icon, label }) => (
          <button
            key={value}
            type="button"
            aria-pressed={draft.decision === value}
            // Only an approval carries a rating, and a new one starts empty.
            onClick={() => change({ decision: value, ...(!needsRating(value) && { rating: null }) })}
          >
            <span aria-hidden="true">{icon}</span> {t(label)}
          </button>
        ))}
      </fieldset>

      {needsRating(draft.decision) && (
        <>
          {scale("rating", "⭐")}
          <ExperimentalLabel />
        </>
      )}
      {scale("confidence", "🎯")}

      <label className="note">
        {t(needsComment(draft.decision) ? "commentRequiredHint" : "comment")}
        <textarea
          value={draft.comment}
          onChange={(e) => change({ comment: e.target.value })}
          maxLength={MAX_COMMENT_LENGTH}
          rows={4}
          disabled={sending}
        />
      </label>
      <p className="counter">
        {draft.comment.length}/{MAX_COMMENT_LENGTH}
      </p>

      {problems.map((problem) => (
        <p key={problem} role="alert">
          <span aria-hidden="true">⚠️</span> {t(`problems.${problem}`)}
        </p>
      ))}
      <button type="button" className="primary" onClick={send} disabled={sending}>
        <span aria-hidden="true">📨</span> {t(sending ? "submitting" : "submit")}
      </button>
    </>
  );
}
