"use client";

import { useTranslations } from "next-intl";
import { useCallback, useMemo } from "react";
import { AppHeader } from "@/components/AppHeader";
import { Loading } from "@/components/Loading";
import { RequireRole } from "@/components/RequireRole";
import { RatingSummaryView, ReviewList } from "@/components/ratings/RatingViews";
import { useOnlineLoad } from "@/components/ratings/useOnlineLoad";
import { useRatingsMessages } from "@/components/ratings/useRatingsMessages";
import { Button } from "@/components/ui/Button";
import { RetryIcon } from "@/components/ui/icons";
import { Notice } from "@/components/ui/Notice";
import { BackLink, Screen, Section, Title } from "@/components/ui/Screen";
import { classify } from "@/lib/api/errors";
import { ratingsApi } from "@/lib/api/ratings";
import { useServices, useStoredSession } from "@/lib/services";
import { useIsOnline } from "@/lib/useIsOnline";

/**
 * What customers said about the worker's jobs: their averages and reviews. Kept
 * apart from the mentor-verified skills on the home screen. Online only:
 * nothing is kept on the phone, and nothing goes through the outbox.
 */
export default function WorkerFeedbackPage() {
  return (
    <RequireRole role="WORKER">
      <AppHeader />
      <Feedback />
    </RequireRole>
  );
}

function Feedback() {
  const session = useStoredSession();
  return session ? <FeedbackFor userId={session.userId} /> : <Loading />;
}

function FeedbackFor({ userId }: { userId: number }) {
  const { r } = useRatingsMessages();
  const tResults = useTranslations("results");
  const { api } = useServices();
  const online = useIsOnline();
  const ratings = useMemo(() => ratingsApi(api, userId), [api, userId]);
  const load = useCallback(() => ratings.feedback(0), [ratings]);
  const [loaded, retry] = useOnlineLoad(load);

  let body;
  if (loaded.state === "loading") body = <Loading inline />;
  else if (loaded.state === "failed") {
    const offline = !online || classify(loaded.error) === "network";
    body = (
      <>
        {!offline && (
          <Notice tone="danger" role="alert" className="mt-5">
            {r.feedback.failed}
          </Notice>
        )}
        <Button variant="secondary" onClick={retry} className="mt-4">
          <RetryIcon className="size-5 shrink-0" />
          {r.feedback.retry}
        </Button>
      </>
    );
  } else {
    const { rating, reviews } = loaded.data;
    body = (
      <>
        <Section id="feedback-rating" title={r.feedback.average} className="mt-6">
          <RatingSummaryView summary={rating} />
        </Section>
        <Section id="feedback-reviews" title={r.feedback.reviews}>
          <ReviewList first={reviews} next={async (page) => (await ratings.feedback(page)).reviews} empty={r.feedback.empty} />
        </Section>
      </>
    );
  }

  return (
    <Screen word="worker">
      <BackLink href="/worker/">{r.feedback.back}</BackLink>
      <Title>{r.feedback.title}</Title>
      {(!online || (loaded.state === "failed" && classify(loaded.error) === "network")) && (
        <Notice tone="offline" role="status" className="mt-5">
          {tResults("offline")}
        </Notice>
      )}
      <Notice tone="info" className="mt-5">
        {r.feedback.note}
      </Notice>
      {body}
    </Screen>
  );
}
