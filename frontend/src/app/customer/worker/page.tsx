"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useTranslations } from "next-intl";
import { useCallback } from "react";
import {
  CustomerGate,
  RatingLine,
  Stars,
  useCustomer,
  useLoad,
  type Customer,
} from "@/components/customer/CustomerScreen";
import { Loading } from "@/components/Loading";
import { Button, buttonClass } from "@/components/ui/Button";
import { Card } from "@/components/ui/Card";
import { MapPinIcon, RetryIcon } from "@/components/ui/icons";
import { Badge, Notice } from "@/components/ui/Notice";
import { BackLink, ROW, ROWS, Screen, Section, Title } from "@/components/ui/Screen";
import { useLocale } from "@/i18n/I18nProvider";
import { isPincode } from "@/lib/api/customer";
import { classify } from "@/lib/api/errors";
import { rupees } from "@/lib/money";
import { useIsOnline } from "@/lib/useIsOnline";

/** One worker: their trades, rating and reviews, and the way to book them. ?id= is the listing. */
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

function ProfileFor({ customer: { client } }: { customer: Customer }) {
  const t = useTranslations("customer.worker");
  const tResults = useTranslations("results");
  const tFind = useTranslations("customer.find");
  const { locale } = useLocale();
  const params = useSearchParams();
  const online = useIsOnline();
  const id = Number(params.get("id"));
  const skill = params.get("skill");

  const load = useCallback(async () => {
    // The listing decides: an unknown or hidden one is a 404. The rest may fail on their own.
    const [worker, rest] = await Promise.all([
      client.worker(id),
      Promise.allSettled([client.rating(id), client.workerSkills(id), client.reviews(id)]),
    ]);
    const [rating, trades, reviews] = rest.map((each) => (each.status === "fulfilled" ? each.value : undefined));
    return {
      worker,
      rating: rating as Awaited<ReturnType<typeof client.rating>> | undefined,
      trades: (trades ?? []) as Awaited<ReturnType<typeof client.workerSkills>>,
      reviews: reviews as Awaited<ReturnType<typeof client.reviews>> | undefined,
    };
  }, [client, id]);
  const [loaded, retry] = useLoad(Number.isInteger(id) && id > 0 ? load : null);

  const date = (when: string) =>
    new Intl.DateTimeFormat(`${locale}-IN`, { dateStyle: "medium" }).format(new Date(when));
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

        <div className="grid gap-1 border-t border-line pt-4">
          <h2 className="text-base font-semibold text-muted">{t("ratingLabel")}</h2>
          {rating ? <RatingLine rating={rating} large /> : <p className="text-muted">{t("noReviews")}</p>}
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

      <Section id="reviews" title={t("reviewsTitle")}>
        {!reviews || reviews.length === 0 ? (
          <p className="mt-3 text-muted">{t("noReviews")}</p>
        ) : (
          <ul className={`mt-3 ${ROWS}`}>
            {reviews.map((review) => (
              <li key={review.id} className={`${ROW} grid gap-1.5`}>
                <p className="flex flex-wrap items-center gap-x-2">
                  <Stars rating={review.rating} />
                  <strong className="font-semibold">{t("rating", { rating: review.rating })}</strong>
                  <span className="text-sm text-muted">{date(review.createdAt)}</span>
                </p>
                {review.comment && <p className="whitespace-pre-wrap">{review.comment}</p>}
              </li>
            ))}
          </ul>
        )}
      </Section>
    </Screen>
  );
}
