"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useTranslations } from "next-intl";
import { useCallback, useEffect, useRef, useState, type FormEvent } from "react";
import { CustomerGate, RatingLine, useCustomer, useLoad, type Customer } from "@/components/customer/CustomerScreen";
import { Loading } from "@/components/Loading";
import { Button, buttonClass } from "@/components/ui/Button";
import { Card } from "@/components/ui/Card";
import { Field, INPUT } from "@/components/ui/Field";
import { ListIcon, MapPinIcon, RetryIcon, SearchIcon } from "@/components/ui/icons";
import { Notice } from "@/components/ui/Notice";
import { Screen, ScreenHead, Title } from "@/components/ui/Screen";
import { classify } from "@/lib/api/errors";
import { isPincode, type Rating, type WorkerMatch } from "@/lib/api/customer";
import { useLocale } from "@/i18n/I18nProvider";
import { rupees } from "@/lib/money";
import { useIsOnline } from "@/lib/useIsOnline";

/** Find workers by trade and pincode. */
export default function FindWorkersPage() {
  return (
    <CustomerGate>
      <Find />
    </CustomerGate>
  );
}

type Query = { skillId: number; pincode: string; trade: string };
type Results =
  | { state: "searching"; query: Query }
  | { state: "done"; query: Query; matches: WorkerMatch[] }
  | { state: "failed"; query: Query; offline: boolean };

function Find() {
  const customer = useCustomer();
  return customer ? <FindFor customer={customer} /> : <Loading />;
}

function FindFor({ customer: { client } }: { customer: Customer }) {
  const t = useTranslations("customer.find");
  const tResults = useTranslations("results");
  const router = useRouter();
  const params = useSearchParams();
  const online = useIsOnline();
  const loadSkills = useCallback(() => client.skills(), [client]);
  const [skills, retrySkills] = useLoad(loadSkills);
  const [skill, setSkill] = useState(params.get("skill") ?? "");
  const [pincode, setPincode] = useState(params.get("pincode") ?? "");
  const [problem, setProblem] = useState<"tradeRequired" | "pincodeInvalid" | null>(null);
  const [results, setResults] = useState<Results | null>(null);
  const [ratings, setRatings] = useState<Record<number, Rating>>({});
  const searched = useRef(0);

  const search = useCallback(
    async (query: Query) => {
      const run = ++searched.current;
      setResults({ state: "searching", query });
      try {
        const matches = await client.search(query.skillId, query.pincode);
        if (run !== searched.current) return;
        setResults({ state: "done", query, matches });
        // Each card's rating comes on its own: one that fails leaves only that card without one.
        for (const { workerId } of matches) {
          client.rating(workerId).then(
            (rating) => setRatings((all) => ({ ...all, [workerId]: rating })),
            (e) => console.warn(`No rating for worker ${workerId}`, e),
          );
        }
      } catch (e) {
        if (run === searched.current) setResults({ state: "failed", query, offline: classify(e) === "network" });
      }
    },
    [client],
  );

  // Opened with a search in its address (the way back from a profile): search again.
  const list = skills.state === "done" ? skills.data : null;
  const fromAddress = useRef(true);
  useEffect(() => {
    if (!list || !fromAddress.current) return;
    fromAddress.current = false;
    const chosen = list.find((each) => String(each.id) === skill);
    // Started after the render, as a reply to the address, not during it.
    if (chosen && isPincode(pincode))
      queueMicrotask(() => void search({ skillId: chosen.id, pincode, trade: chosen.name }));
  }, [list, skill, pincode, search]);

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const chosen = list?.find((each) => String(each.id) === skill);
    if (!chosen) return setProblem("tradeRequired");
    if (!isPincode(pincode)) return setProblem("pincodeInvalid");
    setProblem(null);
    router.replace(`/customer/?skill=${chosen.id}&pincode=${pincode}`);
    void search({ skillId: chosen.id, pincode, trade: chosen.name });
  }

  return (
    <Screen word="customer">
      <ScreenHead className="flex flex-wrap items-end justify-between gap-x-4 gap-y-3">
        <div className="min-w-0">
          <Title>{t("title")}</Title>
          <p className="mt-1 text-muted">{t("lead")}</p>
        </div>
        <Link href="/customer/bookings/" className={buttonClass("secondary")}>
          <ListIcon className="size-5 shrink-0" />
          {t("myBookings")}
        </Link>
      </ScreenHead>

      {!online && (
        <Notice tone="offline" role="status" className="mt-5">
          {tResults("offline")}
        </Notice>
      )}

      <form onSubmit={submit} noValidate className="mt-6 grid gap-5 border-y border-line py-6 sm:grid-cols-[1fr_12rem]">
        <div className="grid gap-1.5">
          <label htmlFor="trade" className="text-base font-semibold">
            {t("trade")}
          </label>
          <select
            id="trade"
            className={INPUT}
            value={skill}
            onChange={(event) => setSkill(event.target.value)}
            aria-invalid={problem === "tradeRequired" || undefined}
            aria-describedby={problem === "tradeRequired" ? "find-problem" : undefined}
            disabled={!list}
          >
            <option value="">{t("chooseTrade")}</option>
            {list?.map((each) => (
              <option key={each.id} value={each.id}>
                {each.name}
              </option>
            ))}
          </select>
          {problem === "tradeRequired" && (
            <p id="find-problem" className="text-sm font-semibold text-danger">
              {t("tradeRequired")}
            </p>
          )}
        </div>
        <Field
          label={t("pincode")}
          hint={t("pincodeHint")}
          inputMode="numeric"
          autoComplete="postal-code"
          maxLength={6}
          value={pincode}
          onChange={(event) => setPincode(event.target.value.trim())}
          error={problem === "pincodeInvalid" ? t("pincodeInvalid") : undefined}
        />
        <Button
          type="submit"
          variant="primary"
          className="sm:col-span-2 sm:justify-self-start"
          disabled={!list || results?.state === "searching"}
        >
          <SearchIcon className="size-5 shrink-0" />
          {t("search")}
        </Button>
      </form>

      {skills.state === "loading" && <Loading inline />}
      {skills.state === "failed" && (
        <div className="mt-5 grid gap-4">
          <Notice tone={classify(skills.error) === "network" ? "offline" : "danger"} role="alert">
            {classify(skills.error) === "network" ? tResults("offline") : t("skillsFailed")}
          </Notice>
          <Button variant="secondary" onClick={retrySkills} className="justify-self-start">
            <RetryIcon className="size-5 shrink-0" />
            {t("retry")}
          </Button>
        </div>
      )}

      {results && <Found results={results} ratings={ratings} onRetry={() => void search(results.query)} />}
    </Screen>
  );
}

function Found({
  results,
  ratings,
  onRetry,
}: {
  results: Results;
  ratings: Record<number, Rating>;
  onRetry: () => void;
}) {
  const t = useTranslations("customer.find");
  const tResults = useTranslations("results");
  const { query } = results;
  return (
    <section aria-labelledby="results" className="mt-8" aria-busy={results.state === "searching"}>
      <h2 id="results" className="text-lg font-bold">
        {t("results", { trade: query.trade, pincode: query.pincode })}
      </h2>
      <div aria-live="polite">
        {results.state === "searching" && <p className="mt-3 text-muted">{t("searching")}</p>}
        {results.state === "done" && results.matches.length > 0 && (
          <p className="mt-1 text-muted">{t("count", { count: results.matches.length })}</p>
        )}
        {results.state === "done" && results.matches.length === 0 && (
          <p className="mt-3">{t("none", { pincode: query.pincode })}</p>
        )}
      </div>
      {results.state === "failed" && (
        <div className="mt-4 grid gap-4">
          <Notice tone={results.offline ? "offline" : "danger"} role="alert">
            {results.offline ? tResults("offline") : t("failed")}
          </Notice>
          <Button variant="secondary" onClick={onRetry} className="justify-self-start">
            <RetryIcon className="size-5 shrink-0" />
            {t("retry")}
          </Button>
        </div>
      )}
      {results.state === "done" && results.matches.length > 0 && (
        <ul className="mt-4 grid gap-4">
          {results.matches.map((match) => (
            <WorkerCard key={match.id} match={match} rating={ratings[match.workerId]} pincode={query.pincode} />
          ))}
        </ul>
      )}
    </section>
  );
}

function WorkerCard({ match, rating, pincode }: { match: WorkerMatch; rating?: Rating; pincode: string }) {
  const t = useTranslations("customer.worker");
  const { locale } = useLocale();
  const name = match.workerName;
  const rate = match.workerDailyRate;
  return (
    <Card as="li" className="grid gap-4">
      <div className="grid gap-1.5">
        <h3 className="font-display text-lg leading-snug font-bold wrap-break-word">{name}</h3>
        <p className="font-semibold">{match.skillName}</p>
        <p className={rate != null ? "text-lg font-bold" : "text-muted"}>
          {rate != null ? t("dailyRate", { rate: rupees(rate, locale) }) : t("noRate")}
        </p>
        {match.experienceYears != null && match.experienceYears > 0 && (
          <p className="text-muted">{t("years", { count: match.experienceYears })}</p>
        )}
        <div className="min-h-7">
          <RatingLine rating={rating} />
        </div>
        {match.workerPincode && (
          <p className="flex items-center gap-2 text-muted">
            <MapPinIcon className="size-5 shrink-0" />
            {t("area", { pincode: match.workerPincode })}
          </p>
        )}
      </div>
      <div className="grid gap-3 sm:flex sm:flex-wrap">
        <Link
          href={`/customer/book/?worker=${match.workerId}&skill=${match.skillId}`}
          className={`${buttonClass("primary")} sm:flex-1`}
        >
          {t("book", { name })}
        </Link>
        <Link
          href={`/customer/worker/?id=${match.workerId}&skill=${match.skillId}&pincode=${pincode}`}
          className={`${buttonClass("secondary")} sm:flex-1`}
        >
          {t("see", { name })}
        </Link>
      </div>
    </Card>
  );
}
