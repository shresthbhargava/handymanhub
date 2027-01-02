"use client";

import { useSearchParams } from "next/navigation";
import { useCallback, useEffect, useMemo, useState, type FormEvent } from "react";
import { fill, useAccountMessages } from "@/components/account/useAccountMessages";
import { CustomerGate, useCustomer, useLoad, type Customer } from "@/components/customer/CustomerScreen";
import { Loading } from "@/components/Loading";
import { Button } from "@/components/ui/Button";
import { INPUT } from "@/components/ui/Field";
import { ChevronDownIcon, SendIcon } from "@/components/ui/icons";
import { Badge, Notice, type BadgeTone } from "@/components/ui/Notice";
import { BackLink, ROW, ROWS, Screen, Section, Title } from "@/components/ui/Screen";
import {
  accountApi,
  failureOf,
  isProblemText,
  PROBLEM_CATEGORIES,
  PROBLEM_MAX,
  type MyProblem,
  type ProblemCategory,
  type ProblemStatus,
} from "@/lib/api/account";
import type { CustomerBooking } from "@/lib/api/customer";
import { useServices } from "@/lib/services";
import { useIsOnline } from "@/lib/useIsOnline";

const FAQ = ["book", "pay", "talk", "cancel", "mentor", "ratings", "wrong"] as const;

const TONES: Record<ProblemStatus, BadgeTone> = { OPEN: "new", REVIEWING: "neutral", RESOLVED: "ok" };

/** Honest answers about how HunarSetu works, and reporting a problem. ?booking= picks the booking. */
export default function CustomerHelpPage() {
  return (
    <CustomerGate>
      <Help />
    </CustomerGate>
  );
}

function Help() {
  const customer = useCustomer();
  const { m } = useAccountMessages();
  const t = m.help;
  return (
    <Screen word="customer">
      <BackLink href="/customer/account/">{t.back}</BackLink>
      <Title>{t.title}</Title>
      <h2 className="text-lg font-bold">{t.faqTitle}</h2>
      <ul className={`mt-3 ${ROWS}`}>
        {FAQ.map((key) => (
          <li key={key}>
            <details className="group">
              <summary
                className={
                  "flex min-h-14 cursor-pointer list-none items-center gap-3 py-3 font-display text-lg font-bold " +
                  "[&::-webkit-details-marker]:hidden"
                }
              >
                <ChevronDownIcon className="size-5 shrink-0 -rotate-90 group-open:rotate-0" />
                {t.faq[key].q}
              </summary>
              <p className="max-w-prose pb-4 ps-8">{t.faq[key].a}</p>
            </details>
          </li>
        ))}
      </ul>
      {customer ? <Problems customer={customer} /> : <Loading inline />}
    </Screen>
  );
}

function Problems({ customer: { session, client: customerClient } }: { customer: Customer }) {
  const { m, locale } = useAccountMessages();
  const t = m.report;
  const { api } = useServices();
  const params = useSearchParams();
  const online = useIsOnline();
  const client = useMemo(() => accountApi(api, session.userId), [api, session.userId]);
  const customerId = session.customerId;

  const loadBookings = useCallback(() => customerClient.bookings(customerId!), [customerClient, customerId]);
  const [bookings] = useLoad(customerId === undefined ? null : loadBookings);
  const loadMine = useCallback(() => client.problems(), [client]);
  const [mine, retryMine] = useLoad(loadMine);
  const [sentHere, setSentHere] = useState<MyProblem[]>([]);

  const asked = params.get("booking") ?? "";
  const [booking, setBooking] = useState(/^\d+$/.test(asked) ? asked : "");
  const [category, setCategory] = useState<ProblemCategory | "">("");
  const [text, setText] = useState("");
  const [problem, setProblem] = useState<"category" | "text" | null>(null);
  const [sending, setSending] = useState(false);
  const [note, setNote] = useState<{ tone: "ok" | "danger" | "offline"; text: string } | null>(null);

  // A fresh list has what this screen sent.
  useEffect(() => {
    if (mine.state !== "done") return;
    queueMicrotask(() => setSentHere([]));
  }, [mine]);

  const format = new Intl.DateTimeFormat(`${locale}-IN`, { dateStyle: "medium" });
  const day = new Intl.DateTimeFormat(`${locale}-IN`, { dateStyle: "medium", timeZone: "UTC" });
  const options: CustomerBooking[] = bookings.state === "done" ? bookings.data : [];

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setNote(null);
    if (!category) return setProblem("category");
    if (!isProblemText(text)) return setProblem("text");
    setProblem(null);
    setSending(true);
    try {
      const sent = await client.report({
        bookingId: booking ? Number(booking) : null,
        category,
        description: text.trim(),
      });
      setSentHere((all) => [sent, ...all]);
      setText("");
      setCategory("");
      setNote({ tone: "ok", text: t.sent });
    } catch (e) {
      console.warn("Could not report a problem", e);
      const why = failureOf(e);
      setNote(
        why === "offline"
          ? { tone: "offline", text: t.offline }
          : why === "tooMany"
            ? { tone: "danger", text: t.tooMany }
            : why === "invalid"
              ? { tone: "danger", text: t.descriptionInvalid }
              : { tone: "danger", text: t.error },
      );
    } finally {
      setSending(false);
    }
  }

  const shown = mine.state === "done" ? [...sentHere, ...mine.data.filter((r) => !sentHere.some((s) => s.id === r.id))] : sentHere;

  return (
    <>
      <Section id="report" title={t.title}>
        <form onSubmit={submit} noValidate className="mt-4 grid gap-5">
          <div className="grid gap-1.5">
            <label htmlFor="report-booking" className="text-base font-semibold">
              {t.booking}
            </label>
            <select
              id="report-booking"
              className={INPUT}
              value={booking}
              onChange={(event) => setBooking(event.target.value)}
            >
              <option value="">{t.noBooking}</option>
              {options.map((each) => (
                <option key={each.id} value={each.id}>
                  {fill(t.bookingOption, {
                    name: each.workerName ?? each.contractorName ?? "",
                    trade: each.skillName,
                    date: day.format(new Date(each.scheduledDate)),
                  })}
                </option>
              ))}
              {/* Asked for by the booking's link before the list has come. */}
              {booking && !options.some((each) => String(each.id) === booking) && (
                <option value={booking}>{fill(t.about, { id: booking })}</option>
              )}
            </select>
          </div>
          <div className="grid gap-1.5">
            <label htmlFor="report-category" className="text-base font-semibold">
              {t.category}
            </label>
            <select
              id="report-category"
              className={INPUT}
              value={category}
              aria-invalid={problem === "category" ? true : undefined}
              aria-describedby={problem === "category" ? "report-category-error" : undefined}
              onChange={(event) => setCategory(event.target.value as ProblemCategory)}
            >
              <option value="" disabled>
                {m.picker.choose}
              </option>
              {PROBLEM_CATEGORIES.map((each) => (
                <option key={each} value={each}>
                  {t.categories[each]}
                </option>
              ))}
            </select>
            {problem === "category" && (
              <p id="report-category-error" className="text-sm font-semibold text-danger">
                {t.categoryRequired}
              </p>
            )}
          </div>
          <div className="grid gap-1.5">
            <label htmlFor="report-text" className="text-base font-semibold">
              {t.description}
            </label>
            <textarea
              id="report-text"
              rows={5}
              maxLength={PROBLEM_MAX}
              aria-describedby={`report-text-hint${problem === "text" ? " report-text-error" : ""}`}
              aria-invalid={problem === "text" ? true : undefined}
              className={INPUT}
              value={text}
              onChange={(event) => setText(event.target.value)}
            />
            <p id="report-text-hint" className="text-sm text-muted">
              {t.descriptionHint}
            </p>
            {problem === "text" && (
              <p id="report-text-error" className="text-sm font-semibold text-danger">
                {t.descriptionInvalid}
              </p>
            )}
          </div>
          <div aria-live="polite">
            {sending && <p className="text-muted">{t.sending}</p>}
            {note && (
              <Notice tone={note.tone} role={note.tone === "ok" ? "status" : "alert"}>
                {note.text}
              </Notice>
            )}
          </div>
          <Button
            type="submit"
            variant="primary"
            disabled={sending || !online}
            className="w-full sm:w-auto sm:justify-self-start"
          >
            <SendIcon className="size-5 shrink-0" />
            {t.submit}
          </Button>
        </form>
      </Section>

      <Section id="my-reports" title={t.mineTitle}>
        {mine.state === "loading" && <Loading inline />}
        {mine.state === "failed" && (
          <div className="mt-3 grid justify-items-start gap-3">
            <Notice tone="offline" role="alert">
              {t.mineFailed}
            </Notice>
            <Button variant="secondary" onClick={retryMine}>
              {m.account.retry}
            </Button>
          </div>
        )}
        {mine.state === "done" && shown.length === 0 && <p className="mt-3 text-muted">{t.mineEmpty}</p>}
        {shown.length > 0 && (
          <ul className={`mt-3 ${ROWS}`}>
            {shown.map((report) => (
              <li key={report.id} className={`${ROW} grid gap-1.5`}>
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <strong className="font-semibold">{t.categories[report.category]}</strong>
                  <Badge tone={TONES[report.status]}>{t.status[report.status]}</Badge>
                </div>
                {report.bookingId != null && (
                  <p className="text-sm text-muted">{fill(t.about, { id: report.bookingId })}</p>
                )}
                <p className="whitespace-pre-wrap wrap-break-word">{report.description}</p>
                <p className="text-sm text-muted">{fill(t.sentOn, { date: format.format(new Date(report.createdAt)) })}</p>
              </li>
            ))}
          </ul>
        )}
      </Section>
    </>
  );
}
