"use client";

import { useCallback, useMemo, useState } from "react";
import { AppHeader } from "@/components/AppHeader";
import { Loading } from "@/components/Loading";
import { RequireRole } from "@/components/RequireRole";
import { ReviewItem } from "@/components/ratings/RatingViews";
import { useOnlineLoad } from "@/components/ratings/useOnlineLoad";
import { fill, useRatingsMessages } from "@/components/ratings/useRatingsMessages";
import { Button } from "@/components/ui/Button";
import { RetryIcon } from "@/components/ui/icons";
import { Badge, Notice } from "@/components/ui/Notice";
import { BackLink, ROW, ROWS, Screen, Title } from "@/components/ui/Screen";
import { hasMore, ratingsApi, type AdminReview, type ReviewPage } from "@/lib/api/ratings";
import { useServices, useStoredSession } from "@/lib/services";
import { useIsOnline } from "@/lib/useIsOnline";

/** Every customer review, newest first, hidden ones too, and hiding an abusive one. Online only. */
export default function AdminReviewsPage() {
  return (
    <RequireRole role="ADMIN">
      <AppHeader />
      <Reviews />
    </RequireRole>
  );
}

function Reviews() {
  const session = useStoredSession();
  return session ? <ReviewsFor userId={session.userId} /> : <Loading />;
}

function ReviewsFor({ userId }: { userId: number }) {
  const { r } = useRatingsMessages();
  const { api } = useServices();
  const online = useIsOnline();
  const ratings = useMemo(() => ratingsApi(api, userId), [api, userId]);
  const load = useCallback(() => ratings.adminReviews(0), [ratings]);
  const [loaded, retry] = useOnlineLoad(load);
  const [more, setMore] = useState<ReviewPage<AdminReview>[]>([]);
  const [changed, setChanged] = useState<Record<number, AdminReview>>({});
  const [asking, setAsking] = useState<number | null>(null);
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);

  async function hide(id: number) {
    setAsking(null);
    setBusy(true);
    setFailed(false);
    try {
      const hidden = await ratings.hide(id);
      setChanged((all) => ({ ...all, [id]: hidden }));
    } catch (e) {
      console.warn(`Could not hide review ${id}`, e);
      setFailed(true);
    } finally {
      setBusy(false);
    }
  }

  async function next(last: ReviewPage<AdminReview>) {
    setBusy(true);
    try {
      const page = await ratings.adminReviews((last.page?.number ?? 0) + 1);
      setMore((all) => [...all, page]);
    } catch (e) {
      console.warn("Could not load more reviews", e);
    } finally {
      setBusy(false);
    }
  }

  const header = (
    <>
      <BackLink href="/admin/">{r.admin.back}</BackLink>
      <Title>{r.admin.title}</Title>
    </>
  );
  if (loaded.state === "loading")
    return (
      <Screen word="admin" wide>
        {header}
        <Loading inline />
      </Screen>
    );
  if (loaded.state === "failed")
    return (
      <Screen word="admin" wide>
        {header}
        <Notice tone={online ? "danger" : "offline"} role="alert">
          {r.admin.failed}
        </Notice>
        <Button variant="secondary" onClick={retry} className="mt-4">
          <RetryIcon className="size-5 shrink-0" />
          {r.admin.retry}
        </Button>
      </Screen>
    );

  const pages = [loaded.data, ...more];
  const last = pages[pages.length - 1];
  const reviews = pages.flatMap((page) => page.content).map((review) => changed[review.id] ?? review);
  return (
    <Screen word="admin" wide>
      {header}
      <p className="text-muted">{r.admin.note}</p>
      {failed && (
        <Notice tone="danger" role="alert" className="mt-4">
          {r.admin.hideFailed}
        </Notice>
      )}
      {reviews.length === 0 ? (
        <p className="mt-5 text-muted">{r.admin.empty}</p>
      ) : (
        <ul className={`mt-5 ${ROWS}`}>
          {reviews.map((review) => (
            <li key={review.id} className={`${ROW} grid gap-2`}>
              <p className="flex flex-wrap items-center gap-x-3 gap-y-1 font-semibold">
                {fill(r.admin.worker, { name: review.workerName ?? "—" })}
                {review.hidden && <Badge tone="danger">{r.admin.hidden}</Badge>}
              </p>
              <ReviewItem review={review} />
              {!review.hidden &&
                (asking === review.id ? (
                  <div
                    role="group"
                    aria-label={r.admin.confirmHide}
                    className="grid gap-3 rounded-md border-2 border-ink p-4"
                  >
                    <p className="font-semibold">{r.admin.confirmHide}</p>
                    <div className="grid gap-3 sm:grid-cols-2">
                      <Button variant="danger" disabled={busy || !online} onClick={() => void hide(review.id)}>
                        {r.admin.yesHide}
                      </Button>
                      <Button variant="secondary" onClick={() => setAsking(null)}>
                        {r.admin.keep}
                      </Button>
                    </div>
                  </div>
                ) : (
                  <Button
                    variant="secondary"
                    className="sm:justify-self-start"
                    disabled={busy || !online}
                    onClick={() => {
                      setFailed(false);
                      setAsking(review.id);
                    }}
                  >
                    {r.admin.hide}
                  </Button>
                ))}
            </li>
          ))}
        </ul>
      )}
      {hasMore(last) && (
        <Button variant="secondary" className="mt-4" disabled={busy} onClick={() => void next(last)}>
          {r.admin.more}
        </Button>
      )}
    </Screen>
  );
}
