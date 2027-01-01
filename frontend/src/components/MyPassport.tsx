"use client";

import { useTranslations } from "next-intl";
import { useEffect, useMemo, useRef, useState } from "react";
import { useLocale } from "@/i18n/I18nProvider";
import {
  failureOf,
  issuePassport,
  KEPT_PASSPORT,
  passportNames,
  passportStatus,
  revokePassports,
  type IssuedPassport,
  type NameForm,
  type PassportFailure,
} from "@/lib/passport/myPassport";
import { passportQr, qrPath } from "@/lib/passport/qr";
import { passportLink } from "@/lib/passport/verifyOrigin";
import { useServices } from "@/lib/services";
import { useIsOnline } from "@/lib/useIsOnline";
import type { Session } from "@/lib/session/session";
import { ExperimentalLabel } from "./ExperimentalLabel";
import { Button } from "./ui/Button";
import { Choice, INPUT } from "./ui/Field";
import { PassportIcon, SendIcon } from "./ui/icons";
import { Notice } from "./ui/Notice";
import { BackLink, Screen, Section, Title } from "./ui/Screen";

type Info = "revoked" | "notCurrent" | "copied" | "copyFailed";
type Notice = { error: PassportFailure } | { info: Info } | null;

const keptFrom = (value: unknown): IssuedPassport | null => {
  const { token, pid, expiresAt } = (value ?? {}) as Record<string, unknown>;
  return typeof token === "string" && typeof pid === "string" && typeof expiresAt === "string"
    ? { token, pid, expiresAt }
    : null;
};

function useDate() {
  const { locale } = useLocale();
  // The pilot's time zone, as /verify/ shows the same dates.
  const format = new Intl.DateTimeFormat(`${locale}-IN`, { dateStyle: "medium", timeZone: "Asia/Kolkata" });
  return (iso: string) => format.format(new Date(iso));
}

/** The last day a passport is valid: it expires at 00:00 IST, when that day has ended. */
const lastValid = (expiresAt: string) => new Date(Date.parse(expiresAt) - 1000).toISOString();

function QrCode({ text, label }: { text: string; label: string }) {
  const { modules } = useMemo(() => passportQr(text), [text]);
  const size = modules.length;
  return (
    <svg
      role="img"
      aria-label={label}
      // As large as the screen allows: a 109-module code needs every pixel.
      className="mx-auto block w-full max-w-[28rem]"
      viewBox={`0 0 ${size} ${size}`}
      shapeRendering="crispEdges"
      xmlns="http://www.w3.org/2000/svg"
    >
      {/* Dark on light whatever the theme: that is what scanners read. */}
      <rect width={size} height={size} fill="#fff" />
      <path d={qrPath(modules)} fill="#000" />
    </svg>
  );
}

/** This build offers no passports: nothing to issue, and nothing said about sharing one. */
export function PassportsOff() {
  const t = useTranslations("passport");
  return (
    <Screen word="passport">
      <BackLink href="/worker/">{t("back")}</BackLink>
      <Title>{t("title")}</Title>
      <p className="mt-4 text-muted">{t("error.not_available")}</p>
    </Screen>
  );
}

/**
 * The worker's skill passport: issue one, show it as a QR code, share its
 * link, or make every passport not current. The last one issued is kept on
 * this phone for this user, so it still shows offline at a job site.
 */
export function MyPassport({ session: { userId, name } }: { session: Session }) {
  const t = useTranslations("passport");
  const tError = useTranslations("passport.error");
  const tCard = useTranslations("landing.card");
  const { api, session } = useServices();
  const online = useIsOnline();
  const date = useDate();
  const [kept, setKept] = useState<IssuedPassport | null | undefined>(undefined);
  const names = passportNames(name);
  // The server refuses a full name over 30 characters: offer the first name instead.
  const [form, setForm] = useState<NameForm>(names.fullFits ? "FULL" : "FIRST");
  const [busy, setBusy] = useState<"issue" | "revoke" | null>(null);
  const [confirming, setConfirming] = useState(false);
  const [notice, setNotice] = useState<Notice>(null);
  const [copyable, setCopyable] = useState<string | null>(null);
  // The pids whose status this page has asked, or that it issued itself.
  const checked = useRef(new Set<string>());
  const shown = useRef<IssuedPassport | null | undefined>(undefined);
  shown.current = kept;

  useEffect(() => {
    let current = true;
    session
      .loadSaved<unknown>(userId, KEPT_PASSPORT)
      .catch(() => undefined)
      .then((value) => {
        if (current) setKept((now) => (now === undefined ? keptFrom(value) : now));
      });
    return () => {
      current = false;
    };
  }, [session, userId]);

  const expired = kept ? Date.parse(kept.expiresAt) <= Date.now() : false;

  // A passport made not current elsewhere, or by a withdrawal, is not shown as if it were current.
  useEffect(() => {
    if (!online || !kept || expired || checked.current.has(kept.pid)) return;
    const { pid } = kept;
    checked.current.add(pid);
    void passportStatus(api, pid).then((status) => {
      if (status !== "not_current" || shown.current?.pid !== pid) return;
      setKept(null);
      setNotice({ info: "notCurrent" });
      void forget();
    });
    // forget only reads stable values.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [api, online, kept, expired]);

  function forget() {
    return session
      .keepSaved(userId, KEPT_PASSPORT, null)
      .catch((e) => console.warn("Could not forget the passport", e));
  }

  async function issue() {
    setBusy("issue");
    setNotice(null);
    setCopyable(null);
    try {
      const passport = await issuePassport(api, userId, form);
      checked.current.add(passport.pid);
      setKept(passport);
      await session
        .keepSaved(userId, KEPT_PASSPORT, passport)
        .catch((e) => console.warn("Could not keep the passport for offline use", e));
    } catch (e) {
      setNotice({ error: failureOf(e) });
    } finally {
      setBusy(null);
    }
  }

  async function revoke() {
    setConfirming(false);
    setBusy("revoke");
    setNotice(null);
    try {
      await revokePassports(api, userId);
      setKept(null);
      setCopyable(null);
      setNotice({ info: "revoked" });
      await forget();
    } catch (e) {
      setNotice({ error: failureOf(e) });
    } finally {
      setBusy(null);
    }
  }

  async function share(url: string) {
    setCopyable(null);
    if (typeof navigator.share === "function") {
      try {
        await navigator.share({ url });
        return;
      } catch (e) {
        // The worker closed the share sheet.
        if (e instanceof DOMException && e.name === "AbortError") return;
      }
    }
    try {
      await navigator.clipboard.writeText(url);
      setNotice({ info: "copied" });
    } catch {
      setNotice({ info: "copyFailed" });
      setCopyable(url);
    }
  }

  const showing = kept && !expired ? kept : null;
  const link = showing ? passportLink(showing.token) : null;
  const disabled = !online || busy !== null;

  return (
    <Screen word="passport">
      <BackLink href="/worker/">{t("back")}</BackLink>
      <Title>{t("title")}</Title>
      <ExperimentalLabel className="mt-2" />

      {!online && kept !== undefined && (
        <Notice tone="offline" role="status" className="mt-5">
          {showing ? t("offline.kept") : t("offline.none")}
        </Notice>
      )}

      <div aria-live="polite">
        {busy === "issue" && <p className="mt-4 text-muted">{t("issuing")}</p>}
        {notice && "info" in notice && (
          <Notice
            tone={notice.info === "copyFailed" ? "danger" : notice.info === "copied" ? "ok" : "info"}
            className="mt-4"
          >
            {t(notice.info)}
          </Notice>
        )}
        {kept && expired && (
          <Notice tone="info" className="mt-4">
            {t("expired", { date: date(kept.expiresAt) })}
          </Notice>
        )}
      </div>
      {/* An alert speaks for itself: inside the polite region it would be said twice. */}
      {notice && "error" in notice && (
        <Notice tone="danger" role="alert" className="mt-4">
          {tError(notice.error)}
        </Notice>
      )}

      {showing && link && (
        // The passport itself: the yellow band, and the code on white whatever the theme.
        <figure className="mx-auto mt-6 max-w-md overflow-hidden rounded-lg border border-line bg-white text-site-slate shadow-badge">
          <div className="bg-helmet px-5 pt-3 text-site-slate">
            {/* The slot a lanyard goes through. */}
            <div aria-hidden="true" className="mx-auto h-2 w-14 rounded-full bg-site-slate/75" />
            <p className="mt-3 font-display text-lg font-extrabold">{tCard("band")}</p>
            <div aria-hidden="true" className="ruler -mx-5 mt-3 h-3" />
          </div>
          <div className="p-4">
            <QrCode text={link} label={t("qrLabel")} />
          </div>
          <figcaption className="border-t-2 border-dashed border-rule-grey px-5 py-3 text-center font-semibold">
            {t("validUntil", { date: date(lastValid(showing.expiresAt)) })}
          </figcaption>
        </figure>
      )}
      {showing && link && (
        <div className="mx-auto mt-4 grid max-w-md gap-3">
          <Button variant="primary" onClick={() => void share(link)} className="w-full">
            <SendIcon className="size-5 shrink-0" />
            {t("share")}
          </Button>
          <Button
            variant="secondary"
            aria-expanded={copyable === link}
            aria-controls="passport-link"
            onClick={() => setCopyable(copyable === link ? null : link)}
            className="w-full"
          >
            {t("showLink")}
          </Button>
        </div>
      )}
      {copyable && (
        <div id="passport-link" className="mx-auto mt-4 grid max-w-md gap-1.5">
          <label htmlFor="passport-link-input" className="font-semibold">
            {t("linkLabel")}
          </label>
          <input
            id="passport-link-input"
            type="text"
            readOnly
            value={copyable}
            onFocus={(e) => e.target.select()}
            className={`${INPUT} text-base`}
          />
        </div>
      )}

      {kept !== undefined && (
        <div className="mt-8 border-t border-line pt-6">
          <fieldset className="m-0 min-w-0 border-0 p-0">
            <legend className="mb-1 p-0 text-lg font-bold font-display">{t("name.legend")}</legend>
            <Choice
              type="radio"
              name="passport-name"
              checked={form === "FULL"}
              disabled={!names.fullFits}
              onChange={() => setForm("FULL")}
            >
              {t("name.full", { name: names.full })}
            </Choice>
            <Choice type="radio" name="passport-name" checked={form === "FIRST"} onChange={() => setForm("FIRST")}>
              {t("name.first", { name: names.first })}
            </Choice>
            {!names.fullFits && <p className="mt-1 text-sm text-muted">{t("name.tooLong")}</p>}
          </fieldset>
          <Button
            variant={showing ? "secondary" : "primary"}
            disabled={disabled}
            onClick={() => void issue()}
            className="mt-4 w-full"
          >
            <PassportIcon className="size-5 shrink-0" />
            {showing ? t("issueAgain") : t("issue")}
          </Button>
          {showing && <p className="mt-2 text-sm text-muted">{t("issueHint")}</p>}
        </div>
      )}

      <Section id="passport-about" title={t("about.title")}>
        <div className="mt-2 grid max-w-prose gap-3 text-muted">
          <p>{t("about.shows")}</p>
          <p>{t("about.who")}</p>
        </div>
      </Section>

      {/* The server ends every open passport, so this needs no copy kept here. */}
      {kept !== undefined && (online || showing) && !confirming && (
        <Button
          variant="danger"
          disabled={disabled}
          onClick={() => setConfirming(true)}
          className="mt-6 w-full sm:w-auto"
        >
          {t("revoke")}
        </Button>
      )}
      {confirming && (
        <section
          role="group"
          aria-label={t("revoke")}
          className="mt-6 grid gap-3 rounded-md border-2 border-danger p-4"
        >
          <p>{t("confirm.text")}</p>
          <div className="grid gap-3 sm:grid-cols-2">
            <Button variant="danger" disabled={disabled} onClick={() => void revoke()}>
              {t("confirm.yes")}
            </Button>
            <Button variant="secondary" onClick={() => setConfirming(false)}>
              {t("confirm.no")}
            </Button>
          </div>
        </section>
      )}
    </Screen>
  );
}
