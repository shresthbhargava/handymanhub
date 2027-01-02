"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useTranslations } from "next-intl";
import {
  useCallback,
  useEffect,
  useRef,
  useState,
  type FormEvent,
} from "react";
import {
  CustomerGate,
  Stars,
  useCustomer,
  useLoad,
  type Customer,
} from "@/components/customer/CustomerScreen";
import {
  useSearchMessages,
  type SearchMessages,
} from "@/components/customer/search/useSearchMessages";
import { Loading } from "@/components/Loading";
import { Button, buttonClass } from "@/components/ui/Button";
import { Card } from "@/components/ui/Card";
import { Choice, Field, INPUT } from "@/components/ui/Field";
import {
  ChevronDownIcon,
  ListIcon,
  MapPinIcon,
  RetryIcon,
  SealIcon,
  SearchIcon,
} from "@/components/ui/icons";
import { Badge, Notice } from "@/components/ui/Notice";
import { Screen, ScreenHead, Title } from "@/components/ui/Screen";
import type { SkillDto } from "@/lib/api/customer";
import { classify } from "@/lib/api/errors";
import { rupees } from "@/lib/money";
import { useIsOnline } from "@/lib/useIsOnline";
import {
  fill,
  findAddress,
  findQuery,
  hasNarrowingFilters,
  initials,
  MAX_RATE,
  NO_FILTERS,
  readFindParams,
  readWhere,
  SORTS,
  whereText,
  widerWhere,
  type Filters,
  type MinRating,
  type SearchSort,
  type Where,
  type WhereProblem,
  type WorkerCardData,
} from "@/lib/workerSearch";

/** Find workers: by trade and place, filtered and sorted by the server, 20 at a time. */
export default function FindWorkersPage() {
  return (
    <CustomerGate>
      <Find />
    </CustomerGate>
  );
}

type More = "idle" | "loading" | "failed";
type Results =
  | { state: "searching"; filters: Filters }
  | {
      state: "done";
      filters: Filters;
      cards: WorkerCardData[];
      total: number;
      last: boolean;
      page: number;
      more: More;
    }
  | { state: "failed"; filters: Filters; offline: boolean };

/** What the form holds, as typed. */
type Form = {
  skill: string;
  where: string;
  minRate: string;
  maxRate: string;
  minRating: "" | `${MinRating}`;
  verifiedOnly: boolean;
  sort: SearchSort;
};

type Problems = {
  where?: WhereProblem;
  minRate?: "rateInvalid";
  maxRate?: "rateInvalid" | "rateOrder";
};

const toForm = (filters: Filters): Form => ({
  skill: filters.skillId === undefined ? "" : String(filters.skillId),
  where: whereText(filters.where),
  minRate: filters.minRate === undefined ? "" : String(filters.minRate),
  maxRate: filters.maxRate === undefined ? "" : String(filters.maxRate),
  minRating:
    filters.minRating === undefined
      ? ""
      : (String(filters.minRating) as Form["minRating"]),
  verifiedOnly: filters.verifiedOnly,
  sort: filters.sort,
});

const rate = (text: string): number | undefined | null => {
  const value = text.trim();
  if (value === "") return undefined;
  return /^\d{1,5}$/.test(value) && Number(value) <= MAX_RATE
    ? Number(value)
    : null;
};

/** The form read and checked: the filters, or what is wrong with it. */
function readForm(form: Form): { filters: Filters } | { problems: Problems } {
  const where = readWhere(form.where);
  const minRate = rate(form.minRate);
  const maxRate = rate(form.maxRate);
  const problems: Problems = {};
  if (where.kind === "invalid") problems.where = where.problem;
  if (minRate === null) problems.minRate = "rateInvalid";
  if (maxRate === null) problems.maxRate = "rateInvalid";
  else if (minRate != null && maxRate !== undefined && minRate > maxRate)
    problems.maxRate = "rateOrder";
  if (Object.keys(problems).length > 0 || where.kind === "invalid")
    return { problems };
  return {
    filters: {
      skillId: form.skill === "" ? undefined : Number(form.skill),
      where,
      minRate: minRate ?? undefined,
      maxRate: maxRate ?? undefined,
      minRating:
        form.minRating === ""
          ? undefined
          : (Number(form.minRating) as MinRating),
      verifiedOnly: form.verifiedOnly,
      sort: form.sort,
    },
  };
}

// Only these open the screen with a search: the services home's and the screen's own.
const SEARCH_PARAMS = [
  "skill",
  "trade",
  "pincode",
  "area",
  "minRate",
  "maxRate",
  "minRating",
  "verified",
  "sort",
];

function Find() {
  const customer = useCustomer();
  return customer ? <FindFor customer={customer} /> : <Loading />;
}

function FindFor({ customer: { client } }: { customer: Customer }) {
  const { m } = useSearchMessages();
  const tResults = useTranslations("results");
  const router = useRouter();
  const params = useSearchParams();
  const online = useIsOnline();
  const loadSkills = useCallback(() => client.skills(), [client]);
  const [skills, retrySkills] = useLoad(loadSkills);
  const [form, setForm] = useState<Form>(() => toForm(NO_FILTERS));
  const [problems, setProblems] = useState<Problems>({});
  const [unknownTrade, setUnknownTrade] = useState<string | null>(null);
  const [results, setResults] = useState<Results | null>(null);
  // Open while it holds a filter the address brought, or one with a problem.
  const [filtersOpen, setFiltersOpen] = useState(false);
  const searched = useRef(0);

  const search = useCallback(
    async (filters: Filters) => {
      const run = ++searched.current;
      setResults({ state: "searching", filters });
      try {
        const page = await client.find(findQuery(filters));
        if (run !== searched.current) return;
        setResults({
          state: "done",
          filters,
          cards: page.content,
          total: page.totalElements,
          last: page.last,
          page: page.pageNumber,
          more: "idle",
        });
      } catch (e) {
        if (run === searched.current)
          setResults({
            state: "failed",
            filters,
            offline: classify(e) === "network",
          });
      }
    },
    [client],
  );

  const showMore = useCallback(async () => {
    if (results?.state !== "done" || results.last || results.more === "loading")
      return;
    const run = searched.current;
    const shown = results;
    setResults({ ...shown, more: "loading" });
    try {
      const page = await client.find(findQuery(shown.filters, shown.page + 1));
      if (run !== searched.current) return;
      setResults({
        ...shown,
        cards: [...shown.cards, ...page.content],
        total: page.totalElements,
        last: page.last,
        page: page.pageNumber,
        more: "idle",
      });
    } catch {
      if (run === searched.current) setResults({ ...shown, more: "failed" });
    }
  }, [client, results]);

  const run = useCallback(
    (filters: Filters) => {
      setForm(toForm(filters));
      setProblems({});
      setUnknownTrade(null);
      router.replace(findAddress(filters));
      void search(filters);
    },
    [router, search],
  );

  // Opened with a search in its address (from the services home, or back from a profile): search.
  const list = skills.state === "done" ? skills.data : null;
  const fromAddress = useRef(true);
  useEffect(() => {
    if (!list || !fromAddress.current) return;
    fromAddress.current = false;
    const filters = readFindParams(params, list);
    const asked = params.get("trade") ?? params.get("skill");
    // Started after the render, as a reply to the address, not during it.
    queueMicrotask(() => {
      setForm(toForm(filters));
      setFiltersOpen(hasNarrowingFilters(filters));
      if (asked && filters.skillId === undefined)
        return setUnknownTrade(params.get("trade") ?? asked);
      if (SEARCH_PARAMS.some((name) => params.has(name))) void search(filters);
    });
  }, [list, params, search]);

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const read = readForm(form);
    if ("problems" in read) {
      if (read.problems.minRate || read.problems.maxRate) setFiltersOpen(true);
      return setProblems(read.problems);
    }
    run(read.filters);
  }

  const set = <K extends keyof Form>(key: K, value: Form[K]) =>
    setForm((all) => ({ ...all, [key]: value }));

  return (
    <Screen word="customer">
      <ScreenHead className="flex flex-wrap items-end justify-between gap-x-4 gap-y-3">
        <div className="min-w-0">
          <Title>{m.title}</Title>
          <p className="mt-1 text-muted">{m.lead}</p>
        </div>
        <Link href="/customer/bookings/" className={buttonClass("secondary")}>
          <ListIcon className="size-5 shrink-0" />
          {m.myBookings}
        </Link>
      </ScreenHead>

      {!online && (
        <Notice tone="offline" role="status" className="mt-5">
          {tResults("offline")}
        </Notice>
      )}

      <form
        onSubmit={submit}
        noValidate
        aria-label={m.form.label}
        className="mt-6 grid gap-5 border-y border-line py-6 sm:grid-cols-2"
      >
        <div className="grid gap-1.5">
          <label htmlFor="trade" className="text-base font-semibold">
            {m.form.trade}
          </label>
          <select
            id="trade"
            className={INPUT}
            value={form.skill}
            onChange={(event) => set("skill", event.target.value)}
            disabled={!list}
          >
            <option value="">{m.form.allTrades}</option>
            {list?.map((each) => (
              <option key={each.id} value={each.id}>
                {each.name}
              </option>
            ))}
          </select>
        </div>
        <Field
          label={m.form.where}
          hint={m.form.whereHint}
          autoComplete="postal-code"
          maxLength={60}
          value={form.where}
          onChange={(event) => set("where", event.target.value)}
          error={problems.where ? m.form[problems.where] : undefined}
        />
        <div className="grid gap-1.5">
          <label htmlFor="sort" className="text-base font-semibold">
            {m.form.sort}
          </label>
          <select
            id="sort"
            className={INPUT}
            value={form.sort}
            onChange={(event) => set("sort", event.target.value as SearchSort)}
          >
            {SORTS.map((sort) => (
              <option key={sort} value={sort}>
                {m.form.sorts[sort]}
              </option>
            ))}
          </select>
        </div>
        <div className="grid gap-1.5">
          <label htmlFor="min-rating" className="text-base font-semibold">
            {m.form.minRating}
          </label>
          <select
            id="min-rating"
            className={INPUT}
            value={form.minRating}
            onChange={(event) =>
              set("minRating", event.target.value as Form["minRating"])
            }
          >
            <option value="">{m.form.anyRating}</option>
            <option value="3">{m.form.rating3}</option>
            <option value="4">{m.form.rating4}</option>
          </select>
        </div>

        <details
          className="group sm:col-span-2"
          open={filtersOpen}
          onToggle={(event) => setFiltersOpen(event.currentTarget.open)}
        >
          <summary className="flex min-h-12 cursor-pointer list-none items-center gap-2 text-base font-semibold [&::-webkit-details-marker]:hidden">
            <ChevronDownIcon className="size-5 shrink-0 group-open:rotate-180" />
            {m.form.filters}
          </summary>
          <div className="mt-3 grid gap-5 sm:grid-cols-2">
            <Field
              label={m.form.minRate}
              hint={m.form.rateHint}
              inputMode="numeric"
              maxLength={5}
              value={form.minRate}
              onChange={(event) => set("minRate", event.target.value.trim())}
              error={problems.minRate ? m.form[problems.minRate] : undefined}
            />
            <Field
              label={m.form.maxRate}
              hint={m.form.rateHint}
              inputMode="numeric"
              maxLength={5}
              value={form.maxRate}
              onChange={(event) => set("maxRate", event.target.value.trim())}
              error={problems.maxRate ? m.form[problems.maxRate] : undefined}
            />
            <p className="text-sm text-muted sm:col-span-2">
              {m.form.rateNote}
            </p>
            <div className="sm:col-span-2">
              <Choice
                type="checkbox"
                checked={form.verifiedOnly}
                onChange={(event) => set("verifiedOnly", event.target.checked)}
                aria-describedby="verified-hint"
              >
                <span className="font-semibold">{m.form.verifiedOnly}</span>
              </Choice>
              <p id="verified-hint" className="ps-9 text-sm text-muted">
                {m.form.verifiedHint}
              </p>
            </div>
          </div>
        </details>

        <Button
          type="submit"
          variant="primary"
          className="sm:col-span-2 sm:justify-self-start"
          disabled={!list || results?.state === "searching"}
        >
          <SearchIcon className="size-5 shrink-0" />
          {m.form.search}
        </Button>
      </form>

      {skills.state === "loading" && <Loading inline />}
      {skills.state === "failed" && (
        <div className="mt-5 grid gap-4">
          <Notice
            tone={classify(skills.error) === "network" ? "offline" : "danger"}
            role="alert"
          >
            {classify(skills.error) === "network"
              ? tResults("offline")
              : m.form.skillsFailed}
          </Notice>
          <Button
            variant="secondary"
            onClick={retrySkills}
            className="justify-self-start"
          >
            <RetryIcon className="size-5 shrink-0" />
            {m.form.retry}
          </Button>
        </div>
      )}
      {unknownTrade && (
        <Notice tone="info" role="status" className="mt-5">
          {fill(m.results.unknownTrade, { trade: unknownTrade })}
        </Notice>
      )}

      {results && (
        <Found
          results={results}
          skills={list ?? []}
          onRetry={() => void search(results.filters)}
          onMore={() => void showMore()}
          onWiden={(where) => run({ ...results.filters, where })}
          onClear={() =>
            run({
              ...NO_FILTERS,
              skillId: results.filters.skillId,
              where: results.filters.where,
              sort: results.filters.sort,
            })
          }
        />
      )}
    </Screen>
  );
}

function whereLabel(m: SearchMessages, where: Where): string {
  if (where.kind === "pincode")
    return fill(m.results.pincode, { pincode: where.pincode });
  if (where.kind === "prefix")
    return fill(m.results.prefix, { prefix: where.prefix });
  if (where.kind === "area") return where.area;
  return m.results.anywhere;
}

function Found({
  results,
  skills,
  onRetry,
  onMore,
  onWiden,
  onClear,
}: {
  results: Results;
  skills: readonly SkillDto[];
  onRetry: () => void;
  onMore: () => void;
  onWiden: (where: Where) => void;
  onClear: () => void;
}) {
  const { m } = useSearchMessages();
  const tResults = useTranslations("results");
  const { filters } = results;
  const trade =
    skills.find((skill) => skill.id === filters.skillId)?.name ??
    m.form.allTrades;
  const wider = widerWhere(filters.where);
  const none = results.state === "done" && results.cards.length === 0;
  return (
    <section
      aria-labelledby="results"
      className="mt-8"
      aria-busy={results.state === "searching"}
    >
      <h2 id="results" className="text-lg font-bold">
        {fill(m.results.heading, {
          trade,
          where: whereLabel(m, filters.where),
        })}
      </h2>
      <div aria-live="polite">
        {results.state === "searching" && (
          <p className="mt-1 text-muted">{m.results.searching}</p>
        )}
        {results.state === "done" && results.total > 0 && (
          <p className="mt-1 text-muted">
            {fill(results.total === 1 ? m.results.countOne : m.results.count, {
              count: results.total,
            })}
          </p>
        )}
        {none && (
          <div className="mt-3 grid gap-2">
            <p>{m.results.none}</p>
            <p className="text-muted">{m.results.noneTry}</p>
          </div>
        )}
      </div>
      {none && (wider || hasNarrowingFilters(filters)) && (
        <div className="mt-4 grid gap-3 sm:flex sm:flex-wrap">
          {wider && (
            <Button variant="secondary" onClick={() => onWiden(wider)}>
              <MapPinIcon className="size-5 shrink-0" />
              {wider.kind === "anywhere"
                ? m.results.everywhere
                : m.results.wider}
            </Button>
          )}
          {hasNarrowingFilters(filters) && (
            <Button variant="secondary" onClick={onClear}>
              {m.results.clearFilters}
            </Button>
          )}
        </div>
      )}
      {results.state === "failed" && (
        <div className="mt-4 grid gap-4">
          <Notice tone={results.offline ? "offline" : "danger"} role="alert">
            {results.offline ? tResults("offline") : m.results.failed}
          </Notice>
          <Button
            variant="secondary"
            onClick={onRetry}
            className="justify-self-start"
          >
            <RetryIcon className="size-5 shrink-0" />
            {m.results.retry}
          </Button>
        </div>
      )}
      {results.state === "searching" && <Skeleton />}
      {results.state === "done" && results.cards.length > 0 && (
        <>
          <ul className="mt-4 grid gap-4">
            {results.cards.map((card) => (
              <WorkerCard
                key={`${card.workerId}-${card.skillId}`}
                card={card}
                where={filters.where}
              />
            ))}
          </ul>
          {results.more === "failed" && (
            <Notice tone="danger" role="alert" className="mt-4">
              {m.results.moreFailed}
            </Notice>
          )}
          {!results.last && (
            <Button
              variant="secondary"
              onClick={onMore}
              disabled={results.more === "loading"}
              className="mt-4 w-full sm:w-auto"
            >
              {m.results.more}
            </Button>
          )}
        </>
      )}
    </section>
  );
}

/** Three cards' shapes while the search runs: nothing in them, and hidden from screen readers. */
function Skeleton() {
  return (
    <ul
      className="mt-4 grid gap-4"
      aria-hidden="true"
      data-testid="search-skeleton"
    >
      {[0, 1, 2].map((n) => (
        <Card as="li" key={n} className="grid gap-3">
          <div className="flex items-center gap-3">
            <span className="size-12 shrink-0 rounded-full bg-ink/8" />
            <span className="h-5 w-40 rounded-md bg-ink/8" />
          </div>
          <span className="h-4 w-56 max-w-full rounded-md bg-ink/6" />
          <span className="h-4 w-32 rounded-md bg-ink/6" />
        </Card>
      ))}
    </ul>
  );
}

function WorkerCard({ card, where }: { card: WorkerCardData; where: Where }) {
  const { m, locale } = useSearchMessages();
  const name = card.workerName;
  const profile = new URLSearchParams({
    id: String(card.workerId),
    skill: String(card.skillId),
  });
  if (where.kind === "pincode") profile.set("pincode", where.pincode);
  return (
    <Card as="li" className="grid gap-4">
      <div className="flex items-start gap-3">
        <span
          aria-hidden="true"
          className="grid size-12 shrink-0 place-items-center rounded-full bg-ink/8 font-display text-lg font-bold text-ink"
        >
          {initials(name)}
        </span>
        <div className="grid min-w-0 gap-0.5">
          <h3 className="font-display text-lg leading-snug font-bold wrap-break-word">
            {name}
          </h3>
          <p className="font-semibold">{card.skillName}</p>
          {card.pincode && (
            <p className="flex items-center gap-2 text-muted">
              <MapPinIcon className="size-5 shrink-0" />
              {fill(m.card.area, { pincode: card.pincode })}
            </p>
          )}
        </div>
      </div>

      <p
        className={card.dailyRate != null ? "text-lg font-bold" : "text-muted"}
      >
        {card.dailyRate != null
          ? fill(m.card.dailyRate, { rate: rupees(card.dailyRate, locale) })
          : m.card.noRate}
      </p>
      {card.experienceYears != null && card.experienceYears > 0 && (
        <p className="text-muted">
          {fill(card.experienceYears === 1 ? m.card.yearsOne : m.card.years, {
            count: card.experienceYears,
          })}
        </p>
      )}

      {/* Two signals, two rows: what mentors checked and what customers said are never one number. */}
      <dl className="grid gap-3 border-t border-line pt-3">
        {card.mentorVerified && (
          <div className="grid gap-1">
            <dt className="text-sm text-muted">{m.card.mentor}</dt>
            <dd className="grid gap-1">
              <span>
                <Badge tone="ok">
                  <SealIcon className="size-4 shrink-0" />
                  {m.card.verified}
                </Badge>
              </span>
              {card.mentorCheckedJobs != null && (
                <span className="text-sm">
                  {fill(
                    card.mentorCheckedJobs === 1
                      ? m.card.checkedJobsOne
                      : m.card.checkedJobs,
                    {
                      count: card.mentorCheckedJobs,
                    },
                  )}
                </span>
              )}
            </dd>
          </div>
        )}
        <div className="grid gap-1">
          <dt className="text-sm text-muted">{m.card.customers}</dt>
          <dd>
            {card.averageRating != null && card.totalReviews > 0 ? (
              <span className="flex flex-wrap items-center gap-x-2 gap-y-0.5">
                <Stars rating={card.averageRating} />
                <strong className="font-semibold">
                  {fill(m.card.rating, {
                    rating: card.averageRating.toFixed(1),
                  })}
                </strong>
                <span className="text-muted">
                  {fill(
                    card.totalReviews === 1
                      ? m.card.reviewsOne
                      : m.card.reviews,
                    { count: card.totalReviews },
                  )}
                </span>
              </span>
            ) : (
              <span className="text-muted">{m.card.noRatings}</span>
            )}
          </dd>
        </div>
      </dl>

      <div className="grid gap-3 sm:flex sm:flex-wrap">
        <Link
          href={`/customer/book/?worker=${card.workerId}&skill=${card.skillId}`}
          className={`${buttonClass("primary")} sm:flex-1`}
        >
          {fill(m.card.book, { name })}
        </Link>
        <Link
          href={`/customer/worker/?${profile.toString()}`}
          className={`${buttonClass("secondary")} sm:flex-1`}
        >
          {fill(m.card.see, { name })}
        </Link>
      </div>
    </Card>
  );
}
