"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useTranslations } from "next-intl";
import { useCallback, useState, type FormEvent } from "react";
import { AddressPicker, SaveThisAddress } from "@/components/account/AddressPicker";
import { CustomerGate, useCustomer, useLoad, type Customer } from "@/components/customer/CustomerScreen";
import { Loading } from "@/components/Loading";
import { Button, buttonClass } from "@/components/ui/Button";
import { Field, INPUT } from "@/components/ui/Field";
import { CalendarIcon, ListIcon, RetryIcon } from "@/components/ui/icons";
import { Notice } from "@/components/ui/Notice";
import { BackLink, Screen, Title } from "@/components/ui/Screen";
import { refusalOf, todayInIndia, type CustomerBooking, type Refusal } from "@/lib/api/customer";
import { classify } from "@/lib/api/errors";
import { useLocale } from "@/i18n/I18nProvider";
import { estimate, rupees } from "@/lib/money";
import { useIsOnline } from "@/lib/useIsOnline";

/** Book a worker: the trade, the start date, how many days, where, and notes. ?worker= is the listing. */
export default function BookWorkerPage() {
  return (
    <CustomerGate>
      <Book />
    </CustomerGate>
  );
}

function Book() {
  const customer = useCustomer();
  return customer ? <BookFor customer={customer} /> : <Loading />;
}

type Problem = "dateRequired" | "daysInvalid";

function BookFor({ customer: { client, session } }: { customer: Customer }) {
  const t = useTranslations("customer.book");
  const tWorker = useTranslations("customer.worker");
  const tFind = useTranslations("customer.find");
  const tResults = useTranslations("results");
  const { locale } = useLocale();
  const params = useSearchParams();
  const online = useIsOnline();
  const workerId = Number(params.get("worker"));
  const valid = Number.isInteger(workerId) && workerId > 0;

  const load = useCallback(async () => {
    const [worker, trades] = await Promise.all([client.worker(workerId), client.workerSkills(workerId)]);
    return { worker, trades };
  }, [client, workerId]);
  const [loaded, retry] = useLoad(valid ? load : null);

  // The form's own state: nothing here is reset by a refusal.
  const [skill, setSkill] = useState(params.get("skill") ?? "");
  const [date, setDate] = useState("");
  const [days, setDays] = useState("1");
  const [address, setAddress] = useState("");
  const [notes, setNotes] = useState("");
  const [problem, setProblem] = useState<Problem | null>(null);
  const [refusal, setRefusal] = useState<Refusal | null>(null);
  const [sending, setSending] = useState(false);
  const [booked, setBooked] = useState<CustomerBooking | null>(null);

  const gone = !valid || (loaded.state === "failed" && classify(loaded.error) === "permanent");
  if (gone)
    return (
      <Screen word="customerBook">
        <BackLink href="/customer/">{tWorker("back")}</BackLink>
        <Notice tone="info" role="alert" className="mt-5">
          {tWorker("gone")}
        </Notice>
      </Screen>
    );
  if (loaded.state === "loading") return <Loading />;
  if (loaded.state === "failed") {
    const offline = !online || classify(loaded.error) === "network";
    return (
      <Screen word="customerBook">
        <BackLink href="/customer/">{tWorker("back")}</BackLink>
        <Notice tone={offline ? "offline" : "danger"} role="alert" className="mt-5">
          {offline ? tResults("offline") : tWorker("failed")}
        </Notice>
        <Button variant="secondary" onClick={retry} className="mt-4">
          <RetryIcon className="size-5 shrink-0" />
          {tFind("retry")}
        </Button>
      </Screen>
    );
  }

  const { worker, trades } = loaded.data;
  const name = worker.name;
  const chosen = trades.find((each) => String(each.skillId) === skill) ?? trades[0];
  const today = todayInIndia();

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const count = Number(days);
    // ISO dates compare as strings; the server reads "today" in India.
    if (!/^\d{4}-\d{2}-\d{2}$/.test(date) || date < today) return setProblem("dateRequired");
    if (!Number.isInteger(count) || count < 1 || count > 365) return setProblem("daysInvalid");
    if (!chosen || session.customerId === undefined) return;
    setProblem(null);
    setRefusal(null);
    setSending(true);
    try {
      setBooked(
        await client.book({
          customerId: session.customerId,
          workerId,
          skillId: chosen.skillId,
          scheduledDate: date,
          durationDays: count,
          address: address.trim(),
          notes: notes.trim(),
        }),
      );
    } catch (e) {
      console.warn(`Could not book worker ${workerId}`, e);
      setRefusal(refusalOf(e));
    } finally {
      setSending(false);
    }
  }

  if (booked)
    return (
      <Screen word="customerBook">
        <Title>{t("title", { name })}</Title>
        <Notice tone="ok" role="status" className="mt-5">
          {t("done", { name })}
        </Notice>
        <Link href="/customer/bookings/" className={`${buttonClass("primary")} mt-6 w-full sm:w-auto`}>
          <ListIcon className="size-5 shrink-0" />
          {t("seeBookings")}
        </Link>
        <SaveThisAddress userId={session.userId} text={address} />
      </Screen>
    );

  const profile = `/customer/worker/?id=${workerId}${chosen ? `&skill=${chosen.skillId}` : ""}`;
  return (
    <Screen word="customerBook">
      <BackLink href={profile}>{t("back", { name })}</BackLink>
      <Title>{t("title", { name })}</Title>
      {!online && (
        <Notice tone="offline" role="status" className="mt-4">
          {tResults("offline")}
        </Notice>
      )}
      {session.customerId === undefined ? (
        <Notice tone="info" role="alert" className="mt-5">
          {t("noCustomer")}
        </Notice>
      ) : (
        <form onSubmit={submit} noValidate className="mt-6 grid gap-5">
          <div className="grid gap-1.5">
            <label htmlFor="book-trade" className="text-base font-semibold">
              {t("trade")}
            </label>
            <select
              id="book-trade"
              className={INPUT}
              value={chosen ? String(chosen.skillId) : ""}
              onChange={(event) => setSkill(event.target.value)}
            >
              {trades.map((each) => (
                <option key={each.id} value={each.skillId}>
                  {each.skillName}
                </option>
              ))}
            </select>
          </div>
          <div className="grid gap-5 sm:grid-cols-2">
            <Field
              label={t("date")}
              type="date"
              min={today}
              value={date}
              onChange={(event) => setDate(event.target.value)}
              error={problem === "dateRequired" ? t("dateRequired") : undefined}
            />
            <Field
              label={t("days")}
              hint={t("daysHint")}
              type="number"
              inputMode="numeric"
              min={1}
              max={365}
              value={days}
              onChange={(event) => setDays(event.target.value)}
              error={problem === "daysInvalid" ? t("daysInvalid") : undefined}
            />
          </div>
          <Estimate rate={worker.dailyRate} days={days} locale={locale} />
          <AddressPicker userId={session.userId} onPick={setAddress} />
          <Area id="book-address" label={t("address")} hint={t("addressHint")} value={address} onChange={setAddress} />
          <Area id="book-notes" label={t("notes")} hint={t("notesHint")} value={notes} onChange={setNotes} />

          <div aria-live="polite">{sending && <p className="text-muted">{t("sending")}</p>}</div>
          {refusal && (
            <Notice tone={refusal === "offline" ? "offline" : "danger"} role="alert">
              {t(`error.${refusal}`, { name })}
            </Notice>
          )}
          <Button
            type="submit"
            variant="primary"
            disabled={sending || !chosen}
            className="w-full sm:w-auto sm:justify-self-start"
          >
            <CalendarIcon className="size-5 shrink-0" />
            {t("submit", { name })}
          </Button>
        </form>
      )}
    </Screen>
  );
}

/**
 * What the booking will cost, as the server will quote it: the worker's rate ×
 * the days, paid in cash to the worker. Only a guide here; the server fixes the
 * price when the booking is made.
 */
function Estimate({ rate, days, locale }: { rate: number | null | undefined; days: string; locale: string }) {
  const t = useTranslations("customer.book");
  const count = Number(days);
  const total = estimate(rate, count);
  return (
    <section aria-live="polite" className="grid gap-1.5 rounded-md border-2 border-line p-4">
      {rate == null ? (
        <p className="text-muted">{t("noEstimate")}</p>
      ) : total !== null ? (
        <>
          <p className="text-xl font-bold">{t("estimate", { total: rupees(total, locale) })}</p>
          <p className="text-muted">{t("estimateHow", { rate: rupees(rate, locale), count })}</p>
        </>
      ) : null}
      <p className="font-semibold">{t("cash")}</p>
    </section>
  );
}

/** A labelled text area, drawn like every other field. */
function Area({
  id,
  label,
  hint,
  value,
  onChange,
}: {
  id: string;
  label: string;
  hint: string;
  value: string;
  onChange: (value: string) => void;
}) {
  return (
    <div className="grid gap-1.5">
      <label htmlFor={id} className="text-base font-semibold">
        {label}
      </label>
      <textarea
        id={id}
        rows={3}
        maxLength={1000}
        aria-describedby={`${id}-hint`}
        className={INPUT}
        value={value}
        onChange={(event) => onChange(event.target.value)}
      />
      <p id={`${id}-hint`} className="text-sm text-muted">
        {hint}
      </p>
    </div>
  );
}
