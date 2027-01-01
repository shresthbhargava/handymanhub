"use client";

import { useTranslations } from "next-intl";
import { useId, useState, type ComponentType, type FormEvent, type SVGProps } from "react";
import { useLocale } from "@/i18n/I18nProvider";
import type { CheckOutcome } from "@/lib/passport/check";
import { tradeName, type TradeNames } from "@/lib/passport/tradeNames";
import type { PassportPayload } from "@/lib/passport/verify";
import { ExperimentalLabel } from "./ExperimentalLabel";
import { LanguageToggle } from "./LanguageToggle";
import { Button, buttonClass } from "./ui/Button";
import { INPUT } from "./ui/Field";
import { AlertIcon, BanIcon, ClockIcon, InfoIcon, KeyIcon, SealIcon, XCircleIcon } from "./ui/icons";
import { Notice } from "./ui/Notice";
import { PageShell } from "./ui/PageShell";

export type { TradeNames };

type Look = { Icon: ComponentType<SVGProps<SVGSVGElement>>; colour: string; frame: string };

// Only a genuine, current passport gets the yellow band: nothing else may look like one.
const LOOK: Record<CheckOutcome["state"], Look> = {
  current: { Icon: SealIcon, colour: "text-ok", frame: "border-line shadow-badge" },
  not_current: { Icon: AlertIcon, colour: "text-ink", frame: "border-field" },
  expired: { Icon: ClockIcon, colour: "text-ink", frame: "border-field" },
  status_unknown: { Icon: InfoIcon, colour: "text-link", frame: "border-field" },
  key_unknown: { Icon: KeyIcon, colour: "text-link", frame: "border-field" },
  not_issued_here: { Icon: KeyIcon, colour: "text-link", frame: "border-field" },
  browser: { Icon: BanIcon, colour: "text-link", frame: "border-field" },
  not_genuine: { Icon: XCircleIcon, colour: "text-danger", frame: "border-danger" },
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
      <p className="mt-5 text-sm text-muted">
        {t("nameOnPassport")}:{" "}
        <strong
          lang={DEVANAGARI.test(payload.name) ? "hi" : undefined}
          className="block font-display text-xl leading-snug font-bold text-ink"
        >
          {payload.name}
        </strong>
      </p>
      {payload.trades.length === 0 ? (
        <p className="mt-4 text-muted">{t("noTrades")}</p>
      ) : (
        <ul className="mt-4 divide-y divide-line border-y border-line">
          {payload.trades.map(({ trade, items, mentors }) => {
            return (
              <li key={trade} className="grid gap-0.5 py-3">
                <h3 className="font-body text-base font-semibold">{tradeName(tradeNames, trade, locale)}</h3>
                <p className="tabular-nums">{t("items", { count: items })}</p>
                <p className="tabular-nums">{t("mentors", { count: mentors })}</p>
              </li>
            );
          })}
        </ul>
      )}
      <div className="mt-4 grid gap-2 text-sm text-muted">
        <p className="font-semibold text-ink">{t("countsOnly")}</p>
        {/* The counts are the issue day's, not today's. */}
        <p>{t("countsAsOf", { date: date(payload.iat) })}</p>
        <div>
          <p>{t("issued", { date: date(payload.iat) })}</p>
          {/* exp is 00:00 IST, when it has already ended: name the day before. */}
          <p>{t("validUntil", { date: date(payload.exp - 1) })}</p>
        </div>
      </div>
    </>
  );
}

function Result({ outcome, tradeNames }: { outcome: CheckOutcome; tradeNames: TradeNames }) {
  const t = useTranslations("verify.state");
  const tCard = useTranslations("landing.card");
  const date = useDate();
  const id = useId();
  const payload = "payload" in outcome ? outcome.payload : null;
  const { Icon, colour, frame } = LOOK[outcome.state];
  return (
    <section
      aria-labelledby={id}
      // An alert, so a screen reader says it at once: nobody should rely on it.
      role={outcome.state === "not_genuine" ? "alert" : undefined}
      className={`mt-6 max-w-md overflow-hidden rounded-lg border-2 bg-surface ${frame}`}
    >
      {outcome.state === "current" && (
        <div aria-hidden="true" className="bg-helmet px-5 pt-3 text-site-slate">
          {/* The slot a lanyard goes through. */}
          <div className="mx-auto h-2 w-14 rounded-full bg-site-slate/75" />
          <p className="mt-3 font-display text-lg font-extrabold">{tCard("band")}</p>
          <div className="ruler -mx-5 mt-3 h-3" />
        </div>
      )}
      <div className="px-5 pt-4 pb-5">
        <h2 id={id} className={`flex items-start gap-2 text-lg ${colour}`}>
          <Icon className="mt-0.5 size-6 shrink-0" />
          {t(`${outcome.state}.title`)}
        </h2>
        <p className="mt-1">{t(`${outcome.state}.body`, { date: payload ? date(payload.iat) : "" })}</p>
        {payload && <Passport payload={payload} tradeNames={tradeNames} />}
      </div>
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
  const pasteId = useId();
  const result = outcome !== null && outcome !== "checking" ? outcome : null;
  const alert = result?.state === "not_genuine";

  function submit(event: FormEvent) {
    event.preventDefault();
    const token = tokenFrom(pasted);
    if (token) onPaste(token);
  }

  return (
    <PageShell title={t("title")} word="verify" actions={<LanguageToggle className={buttonClass("quiet")} />}>
      <ExperimentalLabel className="mt-2" />
      <p className="mt-3 max-w-prose text-muted">{t("intro")}</p>
      <div aria-live="polite">
        {outcome === "checking" && <p className="mt-6 text-muted">{t("checking")}</p>}
        {outcome === null && (
          <Notice tone="info" className="mt-6">
            {t("noToken")}
          </Notice>
        )}
        {result && !alert && <Result outcome={result} tradeNames={tradeNames} />}
      </div>
      {/* An alert speaks for itself: inside the polite region it would be said twice. */}
      {result && alert && <Result outcome={result} tradeNames={tradeNames} />}
      <p className="mt-6 max-w-prose text-sm text-muted">{t("offlineNote")}</p>
      <form onSubmit={submit} className="mt-8 grid max-w-md gap-1.5 border-t border-line pt-6">
        <label htmlFor={pasteId} className="font-semibold">
          {t("paste.label")}
        </label>
        <textarea
          id={pasteId}
          value={pasted}
          onChange={(e) => setPasted(e.target.value)}
          rows={3}
          autoComplete="off"
          autoCapitalize="off"
          spellCheck={false}
          aria-describedby={`${pasteId}-hint`}
          className={`${INPUT} resize-y text-base wrap-anywhere`}
        />
        <p id={`${pasteId}-hint`} className="text-sm text-muted">
          {t("paste.hint")}
        </p>
        <Button variant="secondary" type="submit" className="mt-2 justify-self-start">
          {t("paste.submit")}
        </Button>
      </form>
    </PageShell>
  );
}
