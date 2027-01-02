"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useTranslations } from "next-intl";
import { useCallback, useMemo } from "react";
import { CustomerGate, useCustomer, useLoad, type Customer } from "@/components/customer/CustomerScreen";
import { RatingSummaryView, ReviewList } from "@/components/ratings/RatingViews";
import { useRatingsMessages } from "@/components/ratings/useRatingsMessages";
import { Loading } from "@/components/Loading";
import { Button, buttonClass } from "@/components/ui/Button";
import { Card } from "@/components/ui/Card";
import { MapPinIcon, RetryIcon } from "@/components/ui/icons";
import { Badge, Notice } from "@/components/ui/Notice";
import { BackLink, Screen, Section, Title } from "@/components/ui/Screen";
import { useLocale } from "@/i18n/I18nProvider";
import { isPincode } from "@/lib/api/customer";
import { classify } from "@/lib/api/errors";
import { ratingsApi } from "@/lib/api/ratings";
import { rupees } from "@/lib/money";
import { useServices } from "@/lib/services";
import { useIsOnline } from "@/lib/useIsOnline";

/**
 * One worker: their trades and rate, the way to book them, and two separate
 * blocks: what mentors verified, and what customers said. The two are never
 * combined. ?id= is the listing.
 */
export default function WorkerProfilePage() {
  return (
    <CustomerGate>
      <Profile />
    </CustomerGate>
  );
}

function Profile() {
  const customer = useCustomer();
  return customer ? <ProfileFor customer={customer} /> : <Loading />;
}

/** Where a search came from, so the way back finds it again. */
function searchAddress(params: URLSearchParams) {
  const skill = params.get("skill");
  const pincode = params.get("pincode");
  return skill && pincode && isPincode(pincode) ? `/customer/?skill=${skill}&pincode=${pincode}` : "/customer/";
}

function ProfileFor({ customer: { client, session } }: { customer: Customer }) {
  const t = useTranslations("customer.worker");
  const tResults = useTranslations("results");
  const tFind = useTranslations("customer.find");
  const { locale } = useLocale();
  const { r } = useRatingsMessages();
  const { api } = useServices();
  const ratings = useMemo(() => ratingsApi(api, session.userId), [api, session.userId]);
  const params = useSearchParams();
  const online = useIsOnline();
  const id = Number(params.get("id"));
  const skill = params.get("skill");

  const load = useCallback(async () => {
    // The listing decides: an unknown or hidden one is a 404. The rest may fail on their own.
    const [worker, rest] = await Promise.all([
      client.worker(id),
      Promise.allSettled([ratings.summary(id), client.workerSkills(id), ratings.reviews(id)]),
    ]);
    const [rating, trades, reviews] = rest.map((each) => (each.status === "fulfilled" ? each.value : undefined));
    return {
      worker,
      rating: rating as Awaited<ReturnType<typeof ratings.summary>> | undefined,
      trades: (trades ?? []) as Awaited<ReturnType<typeof client.workerSkills>>,
      reviews: reviews as Awaited<ReturnType<typeof ratings.reviews>> | undefined,
    };
  }, [client, ratings, id]);
  const [loaded, retry] = useLoad(Number.isInteger(id) && id > 0 ? load : null);

  const back = <BackLink href={searchAddress(params)}>{t("back")}</BackLink>;
  const gone =
    !(Number.isInteger(id) && id > 0) || (loaded.state === "failed" && classify(loaded.error) === "permanent");

  if (gone)
    return (
      <Screen word="customerWorker">
        {back}
        <Notice tone="info" role="alert" className="mt-5">
          {t("gone")}
        </Notice>
      </Screen>
    );
  if (loaded.state === "loading") return <Loading />;
  if (loaded.state === "failed") {
    const offline = !online || classify(loaded.error) === "network";
    return (
      <Screen word="customerWorker">
        {back}
        <Notice tone={offline ? "offline" : "danger"} role="alert" className="mt-5">
          {offline ? tResults("offline") : t("failed")}
        </Notice>
        <Button variant="secondary" onClick={retry} className="mt-4">
          <RetryIcon className="size-5 shrink-0" />
          {tFind("retry")}
        </Button>
      </Screen>
    );
  }

  const { worker, rating, trades, reviews } = loaded.data;
  const chosen = trades.find((each) => String(each.skillId) === skill) ?? trades[0];
  const bookHref = `/customer/book/?worker=${worker.id}${chosen ? `&skill=${chosen.skillId}` : ""}`;

  return (
    <Screen word="customerWorker">
      {back}
      {!online && (
        <Notice tone="offline" role="status" className="mt-4">
          {tResults("offline")}
        </Notice>
      )}
      <Card as="article" aria-labelledby="worker-name" className="mt-4 grid gap-5 sm:p-7">
        <div className="grid gap-2">
          <Title id="worker-name" className="mt-0">
            {worker.name}
          </Title>
          <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
            {worker.pincode && (
              <p className="flex items-center gap-2 text-muted">
                <MapPinIcon className="size-5 shrink-0" />
                {t("area", { pincode: worker.pincode })}
              </p>
            )}
            <Badge tone={worker.available ? "ok" : "neutral"}>
              {t(worker.available ? "available" : "notAvailable")}
            </Badge>
          </div>
        </div>

        <div className="grid gap-1 border-t border-line pt-4">
          <h2 className="text-base font-semibold text-muted">{t("rateLabel")}</h2>
          {worker.dailyRate != null ? (
            <p className="text-lg font-bold">
              {t("dailyRate", { rate: rupees(worker.dailyRate, locale) })}
            </p>
          ) : (
            <p className="text-muted">{t("noRate")}</p>
          )}
        </div>

        {trades.length > 0 && (
          <div className="grid gap-2 border-t border-line pt-4">
            <h2 className="text-base font-semibold text-muted">{t("trades")}</h2>
            <ul className="grid gap-1.5">
              {trades.map((each) => (
                <li key={each.id} className="flex flex-wrap items-baseline justify-between gap-x-3">
                  <span className="font-semibold">{each.skillName}</span>
                  {each.experienceYears != null && each.experienceYears > 0 && (
                    <span className="text-muted">{t("years", { count: each.experienceYears })}</span>
                  )}
                </li>
              ))}
            </ul>
          </div>
        )}

        {worker.available && (
          <Link href={bookHref} className={`${buttonClass("primary")} w-full sm:w-auto sm:justify-self-start`}>
            {t("book", { name: worker.name })}
          </Link>
        )}
      </Card>

      {/* Two separate grades, side by side on a wide screen: never averaged into one. */}
      <div className="sm:grid sm:grid-cols-2 sm:gap-x-8">
        <Section id="mentor-verified" title={r.profile.mentorTitle}>
          {/* No mentor-verified data about a listing reaches the marketplace yet: say so, show nothing made up. */}
          <p className="mt-3 text-muted">{r.profile.mentorNone}</p>
        </Section>

        <Section id="customer-rating" title={r.profile.customerTitle}>
          {rating ? <RatingSummaryView summary={rating} /> : <p className="mt-3 text-muted">{r.noRatings}</p>}
        </Section>
      </div>
      <p className="mt-4 text-sm text-muted">{r.profile.separate}</p>

      <Section id="reviews" title={r.profile.latest}>
        {reviews ? (
          <ReviewList first={reviews} next={(page) => ratings.reviews(worker.id, page)} empty={r.profile.noReviews} />
        ) : (
          <p className="mt-3 text-muted">{r.profile.noReviews}</p>
        )}
      </Section>
    </Screen>
  );
}
