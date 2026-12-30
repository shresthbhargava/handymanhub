"use client";

import { useTranslations } from "next-intl";
import { useId, useState, type FormEvent } from "react";
import { useLocale } from "@/i18n/I18nProvider";
import type { CheckOutcome } from "@/lib/passport/check";
import { tradeName, type TradeNames } from "@/lib/passport/tradeNames";
import type { PassportPayload } from "@/lib/passport/verify";
import { ExperimentalLabel } from "./ExperimentalLabel";
import { LanguageToggle } from "./LanguageToggle";

export type { TradeNames };

const ICON: Record<CheckOutcome["state"], string> = {
  current: "✅",
  not_current: "⚠️",
  expired: "⌛",
  status_unknown: "❔",
  key_unknown: "🔑",
  not_issued_here: "🔑",
  browser: "🚫",
  not_genuine: "❌",
};

// Read in a Hindi voice even when the page is in English.
const DEVANAGARI = /[\u0900-\u097F]/;

/** The token in a pasted link's fragment, or the pasted text itself. */
const tokenFrom = (text: string) => text.slice(text.indexOf("#") + 1).trim();

function useDate() {
  const { locale } = useLocale();
  // The pilot's time zone, as the rest of the app shows dates.
  const format = new Intl.DateTimeFormat(`${locale}-IN`, { dateStyle: "medium", timeZone: "Asia/Kolkata" });
  return (seconds: number) => format.format(seconds * 1000);
}

function Passport({ payload, tradeNames }: { payload: PassportPayload; tradeNames: TradeNames }) {
  const t = useTranslations("verify");
  const { locale } = useLocale();
  const date = useDate();
  return (
    <>
      <p>
        {t("nameOnPassport")}: <strong lang={DEVANAGARI.test(payload.name) ? "hi" : undefined}>{payload.name}</strong>
      </p>
      {payload.trades.length === 0 ? (
        <p>{t("noTrades")}</p>
      ) : (
        <ul className="passport-trades">
          {payload.trades.map(({ trade, items, mentors }) => {
            return (
              <li key={trade}>
                <h3>{tradeName(tradeNames, trade, locale)}</h3>
                <p>{t("items", { count: items })}</p>
                <p>{t("mentors", { count: mentors })}</p>
              </li>
            );
          })}
        </ul>
      )}
      <p>{t("countsOnly")}</p>
      {/* The counts are the issue day's, not today's. */}
      <p>{t("countsAsOf", { date: date(payload.iat) })}</p>
      <p>{t("issued", { date: date(payload.iat) })}</p>
      {/* exp is 00:00 IST, when it has already ended: name the day before. */}
      <p>{t("validUntil", { date: date(payload.exp - 1) })}</p>
    </>
  );
}

function Result({ outcome, tradeNames }: { outcome: CheckOutcome; tradeNames: TradeNames }) {
  const t = useTranslations("verify.state");
  const date = useDate();
  const id = useId();
  const payload = "payload" in outcome ? outcome.payload : null;
  return (
    <section
      aria-labelledby={id}
      // An alert, so a screen reader says it at once: nobody should rely on it.
      role={outcome.state === "not_genuine" ? "alert" : undefined}
      className={`verify-result verify-${outcome.state}`}
    >
      <h2 id={id}>
        <span aria-hidden="true">{ICON[outcome.state]}</span> {t(`${outcome.state}.title`)}
      </h2>
      <p>{t(`${outcome.state}.body`, { date: payload ? date(payload.iat) : "" })}</p>
      {payload && <Passport payload={payload} tradeNames={tradeNames} />}
    </section>
  );
}

/**
 * /verify/ as shown: the outcome of checking a passport, "checking" while
 * that runs, or null with no passport to check.
 */
export function VerifyView({
  outcome,
  tradeNames,
  onPaste,
}: {
  outcome: CheckOutcome | "checking" | null;
  tradeNames: TradeNames;
  onPaste: (token: string) => void;
}) {
  const t = useTranslations("verify");
  const [pasted, setPasted] = useState("");
  const result = outcome !== null && outcome !== "checking" ? outcome : null;
  const alert = result?.state === "not_genuine";

  function submit(event: FormEvent) {
    event.preventDefault();
    const token = tokenFrom(pasted);
    if (token) onPaste(token);
  }

  return (
    <>
      <header className="verify-header">
        <LanguageToggle />
      </header>
      <main>
        <h1>{t("title")}</h1>
        <ExperimentalLabel />
        <p>{t("intro")}</p>
        <div aria-live="polite">
          {outcome === "checking" && <p>{t("checking")}</p>}
          {outcome === null && <p>{t("noToken")}</p>}
          {result && !alert && <Result outcome={result} tradeNames={tradeNames} />}
        </div>
        {/* An alert speaks for itself: inside the polite region it would be said twice. */}
        {result && alert && <Result outcome={result} tradeNames={tradeNames} />}
        <p>{t("offlineNote")}</p>
        <form className="fields" onSubmit={submit}>
          <label>
            {t("paste.label")}
            <textarea
              value={pasted}
              onChange={(e) => setPasted(e.target.value)}
              rows={3}
              autoComplete="off"
              autoCapitalize="off"
              spellCheck={false}
            />
          </label>
          <p>{t("paste.hint")}</p>
          <button type="submit">{t("paste.submit")}</button>
        </form>
      </main>
    </>
  );
}
