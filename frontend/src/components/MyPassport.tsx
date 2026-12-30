"use client";

import Link from "next/link";
import { useTranslations } from "next-intl";
import { useEffect, useMemo, useRef, useState, useSyncExternalStore } from "react";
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
import type { Session } from "@/lib/session/session";
import { ExperimentalLabel } from "./ExperimentalLabel";

type Info = "revoked" | "notCurrent" | "copied" | "copyFailed";
type Notice = { error: PassportFailure } | { info: Info } | null;

function subscribe(listener: () => void) {
  window.addEventListener("online", listener);
  window.addEventListener("offline", listener);
  return () => {
    window.removeEventListener("online", listener);
    window.removeEventListener("offline", listener);
  };
}

/** False only when the browser knows it has no network. */
const useOnline = () => useSyncExternalStore(subscribe, () => navigator.onLine, () => true);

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
      className="passport-qr"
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
    <main className="passport-page">
      <Link href="/worker/" className="button">
        <span aria-hidden="true">🏠</span> {t("back")}
      </Link>
      <h1>{t("title")}</h1>
      <p>{t("error.not_available")}</p>
    </main>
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
  const { api, session } = useServices();
  const online = useOnline();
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
    return session.keepSaved(userId, KEPT_PASSPORT, null).catch((e) => console.warn("Could not forget the passport", e));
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
    <main className="passport-page">
      <Link href="/worker/" className="button">
        <span aria-hidden="true">🏠</span> {t("back")}
      </Link>
      <h1>{t("title")}</h1>
      <ExperimentalLabel />
      <section aria-labelledby="passport-about">
        <h2 id="passport-about">{t("about.title")}</h2>
        <p>{t("about.shows")}</p>
        <p>{t("about.who")}</p>
      </section>

      {!online && kept !== undefined && (
        <p role="status">
          <span aria-hidden="true">📵</span> {showing ? t("offline.kept") : t("offline.none")}
        </p>
      )}

      <div aria-live="polite">
        {busy === "issue" && <p>{t("issuing")}</p>}
        {notice && "info" in notice && <p>{t(notice.info)}</p>}
        {kept && expired && <p>{t("expired", { date: date(kept.expiresAt) })}</p>}
      </div>
      {/* An alert speaks for itself: inside the polite region it would be said twice. */}
      {notice && "error" in notice && (
        <p role="alert">
          <span aria-hidden="true">⚠️</span> {tError(notice.error)}
        </p>
      )}

      {showing && link && (
        <figure className="passport-card">
          <QrCode text={link} label={t("qrLabel")} />
          <figcaption>{t("validUntil", { date: date(lastValid(showing.expiresAt)) })}</figcaption>
          <button type="button" onClick={() => void share(link)}>
            <span aria-hidden="true">📤</span> {t("share")}
          </button>
          <button
            type="button"
            aria-expanded={copyable === link}
            aria-controls="passport-link"
            onClick={() => setCopyable(copyable === link ? null : link)}
          >
            {t("showLink")}
          </button>
        </figure>
      )}
      {copyable && (
        <label id="passport-link" className="passport-link">
          {t("linkLabel")}
          <input type="text" readOnly value={copyable} onFocus={(e) => e.target.select()} />
        </label>
      )}

      {kept !== undefined && (
        <>
          <fieldset className="checklist">
            <legend>{t("name.legend")}</legend>
            <label>
              <input
                type="radio"
                name="passport-name"
                checked={form === "FULL"}
                disabled={!names.fullFits}
                onChange={() => setForm("FULL")}
              />
              {t("name.full", { name: names.full })}
            </label>
            <label>
              <input type="radio" name="passport-name" checked={form === "FIRST"} onChange={() => setForm("FIRST")} />
              {t("name.first", { name: names.first })}
            </label>
            {!names.fullFits && <p>{t("name.tooLong")}</p>}
          </fieldset>
          <button type="button" className="primary" disabled={disabled} onClick={() => void issue()}>
            <span aria-hidden="true">🪪</span> {showing ? t("issueAgain") : t("issue")}
          </button>
          {showing && <p>{t("issueHint")}</p>}
        </>
      )}

      {/* The server ends every open passport, so this needs no copy kept here. */}
      {kept !== undefined && (online || showing) && !confirming && (
        <button type="button" disabled={disabled} onClick={() => setConfirming(true)}>
          {t("revoke")}
        </button>
      )}
      {confirming && (
        <section role="group" aria-label={t("revoke")} className="passport-confirm">
          <p>{t("confirm.text")}</p>
          <button type="button" disabled={disabled} onClick={() => void revoke()}>
            {t("confirm.yes")}
          </button>
          <button type="button" onClick={() => setConfirming(false)}>
            {t("confirm.no")}
          </button>
        </section>
      )}
    </main>
  );
}
