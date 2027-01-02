"use client";

import { useTranslations } from "next-intl";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { ApiError } from "@/lib/api/errors";
import type { ConsentText, MentorSummary, PilotWorker, TradeResponse } from "@/lib/api/types";
import {
  clearPendingListing,
  listingStep,
  problemsFrom,
  readPendingListing,
  savePendingListing,
  isDailyRate,
  type ListingFields,
  type Problem,
} from "@/lib/onboarding";
import { normalizePhone, PHONE, PIN } from "@/lib/phone";
import { useServices } from "@/lib/services";
import { ConsentBlock, type Method } from "./ConsentBlock";
import { Alerts, FORM, Input, only, Select } from "./fields";
import { LoadFailed } from "./LoadFailed";
import { SupervisorPicker } from "./SupervisorPicker";
import { useOnline } from "./useOnline";
import { Button } from "@/components/ui/Button";
import { PlusIcon, RetryIcon } from "@/components/ui/icons";
import { Notice } from "@/components/ui/Notice";

type Listing = ListingFields & { id: number };
type Pending = { id: number; name: string | null };
type Done = { key: "created" | "alreadyOnboarded"; name: string };

// Every other problem is shown above the button.
const SHOWN_AT_FIELD: Problem[] = [
  "name",
  "nameCharacters",
  "phone",
  "phoneTaken",
  "listingPhoneTaken",
  "pin",
  "dailyRate",
  "district",
  "supervisor",
];

/**
 * A worker's account takes two calls: their marketplace listing, then the account
 * with its consent. If the second fails, the listing is remembered and the next
 * attempt reuses it, so that no second public listing is made.
 */
export function WorkerForm({ userId, onSending }: { userId: number; onSending: (sending: boolean) => void }) {
  const t = useTranslations("admin");
  const tCommon = useTranslations("common");
  const { api } = useServices();
  const trades = useOnline<TradeResponse[]>(userId, "/api/v1/trades");
  const mentors = useOnline<MentorSummary[]>(userId, "/api/v1/admin/mentors");
  const [language, setLanguage] = useState<"hi" | "en">("hi");
  const consent = useOnline<ConsentText>(userId, `/api/v1/consent/current?lang=${language}`);
  // Until the new language's text arrives, the old one is still held.
  const wording = consent.data?.language === language ? consent.data : undefined;
  const [supervisor, setSupervisor] = useState({ tradeId: "", mentorId: "" });
  const [method, setMethod] = useState<Method | null>(null);
  // The text that was ticked: another version or language has not been read out.
  const [agreedTo, setAgreedTo] = useState<string | null>(null);
  const textKey = wording ? `${wording.version}:${wording.language}` : null;
  const agreed = textKey !== null && agreedTo === textKey;

  const [pending, setPending] = useState<Pending | null>(() => {
    const id = readPendingListing();
    return id === null ? null : { id, name: null };
  });
  const [problems, setProblems] = useState<Problem[]>([]);
  const [done, setDone] = useState<Done | null>(null);
  const [sending, setSending] = useState(false);
  // State lags a double tap; this doesn't.
  const busy = useRef(false);
  const form = useRef<HTMLFormElement>(null);
  const options = { asUser: userId, timeoutMs: 30_000 };

  // Says whose listing is waiting. After a reload only its id is known, and until
  // the name is shown nothing is sent: the next attempt would rewrite that listing.
  const [nameAttempt, setNameAttempt] = useState(0);
  const unnamed = pending && pending.name === null ? pending.id : null;
  useEffect(() => {
    if (unnamed === null) return;
    let current = true;
    api.request<Listing>("GET", `/api/v1/workers/${unnamed}`, undefined, { asUser: userId }).then(
      (listing) => current && setPending((held) => (held?.id === unnamed ? { id: unnamed, name: listing.name } : held)),
      (e) => {
        // It has gone: there is nothing left to guard.
        if (current && e instanceof ApiError && e.status === 404) return forget();
        console.warn("Could not read the unfinished listing", e);
      },
    );
    return () => {
      current = false;
    };
  }, [api, userId, unnamed, nameAttempt]);

  function forget() {
    clearPendingListing();
    setPending(null);
  }

  function empty() {
    form.current?.reset();
    setSupervisor({ tradeId: "", mentorId: "" });
    setMethod(null);
    setAgreedTo(null);
    setLanguage("hi");
    setProblems([]);
  }

  /** The listing waiting from an earlier attempt, if it is still there. */
  async function pendingListing(): Promise<Listing | null> {
    if (!pending) return null;
    try {
      return await api.request<Listing>("GET", `/api/v1/workers/${pending.id}`, undefined, options);
    } catch (e) {
      if (!(e instanceof ApiError && e.status === 404)) throw e;
      forget();
      return null;
    }
  }

  async function onboard(fields: ListingFields, account: Record<string, unknown>): Promise<Done> {
    const listing = await pendingListing();
    const owner = listing
      ? (await api.request<PilotWorker[]>("GET", "/api/v1/pilot/workers", undefined, options)).find(
          (worker) => worker.workerListingId === listing.id,
        )
      : undefined;
    const step = listingStep(listing, owner !== undefined, fields);
    if (step === "done") return { key: "alreadyOnboarded", name: owner!.name };

    let listingId = listing?.id;
    if (step === "create") {
      // No pincode: it would put the pilot's worker in the customers' search.
      listingId = (await api.request<Listing>("POST", "/api/v1/workers", fields, options)).id;
      savePendingListing(listingId);
      setPending({ id: listingId, name: fields.name });
    } else if (step === "update") {
      await api.request("PUT", `/api/v1/workers/${listingId}`, fields, options);
      setPending({ id: listingId!, name: fields.name });
    }
    await api.request("POST", "/api/v1/admin/workers", { ...account, workerId: listingId }, options);
    return { key: "created", name: fields.name };
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy.current || !agreed || !wording || unnamed !== null) return;
    const data = new FormData(event.currentTarget);
    const value = (key: string) => String(data.get(key) ?? "").trim();
    const name = value("name");
    const phone = normalizePhone(value("phone"));
    const pin = value("pin");
    const rate = value("dailyRate");
    const district = value("district");

    const found: Problem[] = [];
    if (!name) found.push("name");
    if (!PHONE.test(phone)) found.push("phone");
    if (!PIN.test(pin)) found.push("pin");
    // Optional: a worker with none is listed with "Rate not set".
    if (rate !== "" && !isDailyRate(rate)) found.push("dailyRate");
    if (!district) found.push("district");
    if (!method) found.push("method");
    setProblems(found);
    setDone(null);
    // Everything is checked before the first call, so that no listing is made for a form that can't be sent.
    if (found.length > 0) return;

    busy.current = true;
    setSending(true);
    onSending(true);
    try {
      const result = await onboard(
        { name, phone, dailyRate: rate === "" ? null : Number(rate) },
        {
          name,
          phone,
          pin,
          supervisingMentorProfileId: supervisor.mentorId ? Number(supervisor.mentorId) : null,
          district,
          preferredLanguage: language,
          consent: {
            version: wording.version,
            language: wording.language,
            method,
            ...(method === "WITNESSED" && { witnessUserId: userId }),
          },
        },
      );
      forget();
      empty();
      setDone(result);
    } catch (e) {
      // The error only: the request holds a PIN.
      console.warn("Could not onboard the worker", e);
      const next = problemsFrom(e);
      setProblems(next);
      if (next.includes("consentStale")) consent.reload();
    }
    busy.current = false;
    setSending(false);
    onSending(false);
  }

  function newWorker() {
    forget();
    empty();
    setDone(null);
  }

  if (trades.data === null) return <LoadFailed retry={trades.reload} />;
  if (mentors.data === null) return <LoadFailed retry={mentors.reload} />;

  return (
    <>
      <Button variant="quiet" size="compact" onClick={newWorker} disabled={sending} className="-ms-3">
        <PlusIcon className="size-5 shrink-0" />
        {t("newWorker")}
      </Button>
      {pending && !sending && (
        <Notice tone="info" role="status" className="mt-3 max-w-xl">
          {pending.name === null ? t("pendingUnknown") : t("pendingListing", { name: pending.name })}
        </Notice>
      )}
      {unnamed !== null && (
        <Button variant="secondary" onClick={() => setNameAttempt((n) => n + 1)} className="mt-3">
          <RetryIcon className="size-5 shrink-0" />
          {t("retry")}
        </Button>
      )}
      {/* post: a form sent without the script must never put a PIN in the URL. */}
      <form method="post" noValidate onSubmit={submit} ref={form} className={`mt-4 ${FORM}`}>
        <Input label={t("name")} name="name" maxLength={100} problems={only(problems, "name", "nameCharacters")} />
        <Input
          label={t("phone")}
          name="phone"
          type="tel"
          inputMode="numeric"
          maxLength={16}
          problems={only(problems, "phone", "phoneTaken", "listingPhoneTaken")}
        />
        <Input label={t("pin")} name="pin" inputMode="numeric" maxLength={6} problems={only(problems, "pin")} />
        <Input
          label={t("dailyRate")}
          hint={t("dailyRateHint")}
          name="dailyRate"
          inputMode="decimal"
          problems={only(problems, "dailyRate")}
        />
        <Input label={t("district")} name="district" maxLength={80} problems={only(problems, "district")} />
        <SupervisorPicker
          trades={trades.data ?? []}
          mentors={mentors.data ?? []}
          {...supervisor}
          emptyLabel={t("noSupervisor")}
          onChange={(tradeId, mentorId) => setSupervisor({ tradeId, mentorId })}
          problems={problems}
        />
        <Select label={t("language")} value={language} onChange={(value) => setLanguage(value as "hi" | "en")}>
          <option value="hi">{t("languages.hi")}</option>
          <option value="en">{t("languages.en")}</option>
        </Select>

        <h2 className="mt-4 border-t border-line pt-6 text-lg font-bold sm:text-xl">{t("consent")}</h2>
        {consent.data === null ? (
          <>
            <Notice tone="offline" role="alert">
              {t("consentFailed")}
            </Notice>
            <Button variant="secondary" onClick={consent.reload} className="justify-self-start">
              <RetryIcon className="size-5 shrink-0" />
              {t("retry")}
            </Button>
          </>
        ) : wording ? (
          <ConsentBlock
            consent={wording}
            method={method}
            onMethod={setMethod}
            agreed={agreed}
            onAgreed={(ticked) => setAgreedTo(ticked ? textKey : null)}
          />
        ) : (
          <p role="status" className="text-muted">
            {tCommon("loading")}
          </p>
        )}

        <Alerts problems={problems.filter((p) => !SHOWN_AT_FIELD.includes(p))} />
        {done && (
          <Notice tone="ok" role="status">
            {t(done.key, { name: done.name })}
          </Notice>
        )}
        <Button
          variant="primary"
          type="submit"
          disabled={!agreed || sending || unnamed !== null}
          className="min-h-14 text-lg"
        >
          <PlusIcon className="size-5 shrink-0" />
          {t(sending ? "saving" : "createWorker")}
        </Button>
      </form>
    </>
  );
}
