"use client";

import { useRouter, useSearchParams } from "next/navigation";
import { useTranslations } from "next-intl";
import { Suspense, useEffect, useRef, useState, type ComponentType, type SVGProps } from "react";
import { AppHeader } from "@/components/AppHeader";
import { ExperimentalLabel } from "@/components/ExperimentalLabel";
import { Loading } from "@/components/Loading";
import { useOutbox } from "@/components/OutboxStatus";
import { RequireRole } from "@/components/RequireRole";
import { ReviewPhotos } from "@/components/ReviewPhotos";
import { Button, TOGGLE } from "@/components/ui/Button";
import { Choice, INPUT } from "@/components/ui/Field";
import {
  CheckCircleIcon,
  ChevronLeftIcon,
  InfoIcon,
  PeopleIcon,
  RetryIcon,
  SendIcon,
  XCircleIcon,
} from "@/components/ui/icons";
import { Badge, Notice } from "@/components/ui/Notice";
import { BackLink, Screen, ScreenHead, Title } from "@/components/ui/Screen";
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
  type Notice as ReviewNotice,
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
      <Button variant="quiet" size="compact" disabled className="-ms-2 no-underline">
        <ChevronLeftIcon className="size-5 shrink-0" />
        {t("back")}
      </Button>
    );
  }
  return <BackLink href="/mentor/">{t("back")}</BackLink>;
}

/** The item from the queue already fetched, or from a fresh one. */
function Item({ userId, evidenceId }: { userId: number; evidenceId: string }) {
  const t = useTranslations("mentor");
  const { locale } = useLocale();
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
    <Screen word="mentorReview">
      <ScreenHead>
        <BackToQueue disabled={sending} />
      </ScreenHead>
      {/* The task's name, in the dark band with the way back. */}
      {item && item !== "missing" && <Title>{locale === "hi" ? item.task.nameHi : item.task.nameEn}</Title>}
      {item === null ? (
        <>
          <Notice tone="offline" role="alert" className="mt-5">
            {t("queueOffline")}
          </Notice>
          <Button
            variant="secondary"
            className="mt-4"
            onClick={() => {
              setItem(undefined);
              setAttempt((n) => n + 1);
            }}
          >
            <RetryIcon className="size-5 shrink-0" />
            {t("retry")}
          </Button>
        </>
      ) : item === "missing" ? (
        <Notice tone="danger" role="alert" className="mt-5">
          {t("missing")}
        </Notice>
      ) : (
        <ReviewForm userId={userId} item={item} sending={sending} setSending={setSending} />
      )}
    </Screen>
  );
}

const DECISIONS: {
  value: Decision;
  Icon: ComponentType<SVGProps<SVGSVGElement>>;
  label: "approve" | "needsMore" | "reject";
}[] = [
  { value: "APPROVED", Icon: CheckCircleIcon, label: "approve" },
  { value: "NEEDS_MORE", Icon: InfoIcon, label: "needsMore" },
  { value: "REJECTED", Icon: XCircleIcon, label: "reject" },
];

const FIELDSET = "m-0 mt-6 min-w-0 border-0 p-0";
const LEGEND = "mb-2 p-0 font-display text-lg font-bold";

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
  function finish(notice: ReviewNotice) {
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

  const scale = (field: "rating" | "confidence") => (
    <fieldset className={FIELDSET} disabled={sending}>
      <legend className={LEGEND}>{t(field)}</legend>
      {/* Five of 48 px fit a 320 px screen: no icons, small gaps. */}
      <div className="grid grid-cols-5 gap-1.5 sm:max-w-md sm:gap-2">
        {[1, 2, 3, 4, 5].map((value) => (
          <button
            key={value}
            type="button"
            aria-pressed={draft[field] === value}
            onClick={() => change({ [field]: value })}
            className={`${TOGGLE} font-display text-lg font-bold tabular-nums`}
          >
            {value}
          </button>
        ))}
      </div>
    </fieldset>
  );

  return (
    <>
      {item.captureMode === "ASSISTED" && (
        <p className="mt-2">
          <Badge tone="neutral">
            <PeopleIcon className="size-4 shrink-0" />
            {t("assisted")}
          </Badge>
        </p>
      )}
      <p className="mt-3 text-sm text-muted">
        {t("deviceTime", { time: item.deviceCapturedAt ? dateTime(item.deviceCapturedAt) : t("timeUnknown") })}
        <br />
        {t("serverTime", { time: dateTime(item.serverReceivedAt) })}
      </p>

      <h2 className="mt-8 text-lg font-bold">{t("photos")}</h2>
      <ReviewPhotos urls={item.photoUrls} refresh={freshPhotos} />

      <h2 className="mt-8 text-lg font-bold">{t("note")}</h2>
      {item.note ? (
        <blockquote className="m-0 mt-2 border-s-4 border-line ps-3 whitespace-pre-wrap">{item.note}</blockquote>
      ) : (
        <p className="mt-2 text-muted">{t("noNote")}</p>
      )}

      <div className="mt-8 border-t border-line pt-2">
        {rubric.length > 0 && (
          <fieldset className={FIELDSET} disabled={sending}>
            <legend className={LEGEND}>{t("checklist")}</legend>
            {rubric.map((each) => (
              <Choice
                key={each.id}
                type="checkbox"
                checked={draft.checks[each.id] === true}
                onChange={(e) => change({ checks: { ...draft.checks, [each.id]: e.target.checked } })}
              >
                {locale === "hi" ? each.textHi : each.textEn}
              </Choice>
            ))}
          </fieldset>
        )}

        <fieldset className={FIELDSET} disabled={sending}>
          <legend className={LEGEND}>{t("decision")}</legend>
          <div className="grid grid-cols-3 gap-2 sm:max-w-lg">
            {DECISIONS.map(({ value, Icon, label }) => (
              <button
                key={value}
                type="button"
                aria-pressed={draft.decision === value}
                // Only an approval carries a rating, and a new one starts empty.
                onClick={() => change({ decision: value, ...(!needsRating(value) && { rating: null }) })}
                className={`${TOGGLE} min-h-20 flex-col leading-tight`}
              >
                <Icon className="size-6 shrink-0" />
                {t(label)}
              </button>
            ))}
          </div>
        </fieldset>

        {needsRating(draft.decision) && (
          <>
            {scale("rating")}
            <ExperimentalLabel className="mt-2" />
          </>
        )}
        {scale("confidence")}

        <div className="mt-6 grid gap-1.5">
          <label htmlFor="review-comment" className="font-display text-lg font-bold">
            {t(needsComment(draft.decision) ? "commentRequiredHint" : "comment")}
          </label>
          <textarea
            id="review-comment"
            value={draft.comment}
            onChange={(e) => change({ comment: e.target.value })}
            maxLength={MAX_COMMENT_LENGTH}
            rows={4}
            disabled={sending}
            aria-describedby="review-comment-count"
            className={`${INPUT} resize-y`}
          />
          <p id="review-comment-count" className="text-end text-sm text-muted">
            {draft.comment.length}/{MAX_COMMENT_LENGTH}
          </p>
        </div>

        <div className="mt-2 grid gap-2">
          {problems.map((problem) => (
            <Notice key={problem} tone="danger" role="alert">
              {t(`problems.${problem}`)}
            </Notice>
          ))}
        </div>
        <Button variant="primary" onClick={send} disabled={sending} className="mt-5 min-h-14 w-full text-lg">
          <SendIcon className="size-5 shrink-0" />
          {t(sending ? "submitting" : "submit")}
        </Button>
      </div>
    </>
  );
}
