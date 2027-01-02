"use client";

import { useTranslations } from "next-intl";
import { useCallback, useEffect, useId, useRef, useState, type FormEvent } from "react";
import { useLocale } from "@/i18n/I18nProvider";
import { classify } from "@/lib/api/errors";
import { MESSAGE_MAX, type BookingMessage, type BookingMessagesApi } from "@/lib/api/messages";
import { useIsOnline } from "@/lib/useIsOnline";
import { Button } from "./ui/Button";
import { INPUT } from "./ui/Field";
import { RetryIcon, SendIcon } from "./ui/icons";
import { Notice } from "./ui/Notice";

type SendFailure = "empty" | "tooMany" | "closed" | "failed" | "offline";

function sendFailureOf(e: unknown): SendFailure {
  const kind = classify(e);
  if (kind === "network") return "offline";
  const status = (e as { status?: number }).status;
  if (status === 429) return "tooMany";
  if (status === 409) return "closed";
  return "failed";
}

/**
 * A booking's notes between its customer and its worker: the only way they
 * talk, with no phone numbers. Loaded when opened and on Refresh, and after a
 * send; never in real time. Online only: nothing goes to the outbox, and with
 * no network the thread says so and nothing can be sent.
 * `open` is whether the booking still takes messages (PENDING, CONFIRMED or
 * IN_PROGRESS); a finished one is read-only.
 */
export function BookingThread({
  client,
  bookingId,
  open,
}: {
  client: BookingMessagesApi;
  bookingId: number;
  open: boolean;
}) {
  const t = useTranslations("messages");
  const { locale } = useLocale();
  const online = useIsOnline();
  const id = useId();
  const [thread, setThread] = useState<BookingMessage[] | "loading" | "failed">("loading");
  const [draft, setDraft] = useState("");
  const [sending, setSending] = useState(false);
  const [failure, setFailure] = useState<SendFailure | null>(null);
  // Only the latest load may set the thread.
  const loads = useRef(0);

  const load = useCallback(async () => {
    const run = ++loads.current;
    setThread((now) => (Array.isArray(now) ? now : "loading"));
    try {
      const messages = await client.messages(bookingId);
      if (run === loads.current) setThread(messages);
    } catch (e) {
      console.warn(`Could not load the messages of booking ${bookingId}`, classify(e));
      if (run === loads.current) setThread((now) => (Array.isArray(now) ? now : "failed"));
    }
  }, [client, bookingId]);

  useEffect(() => {
    // Started after the render, as a reply to opening the thread.
    queueMicrotask(() => void load());
  }, [load]);

  const time = new Intl.DateTimeFormat(`${locale}-IN`, {
    dateStyle: "medium",
    timeStyle: "short",
    timeZone: "Asia/Kolkata",
  });

  async function send(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const body = draft.trim();
    if (!body) return setFailure("empty");
    setFailure(null);
    setSending(true);
    try {
      await client.sendMessage(bookingId, body);
      setDraft("");
      await load();
    } catch (e) {
      // Never the text: a log must not carry what one wrote to the other.
      console.warn(`Could not send a message on booking ${bookingId}`, classify(e));
      const why = sendFailureOf(e);
      setFailure(why);
      if (why === "closed") void load();
    } finally {
      setSending(false);
    }
  }

  const loaded = Array.isArray(thread) ? thread : null;
  const counterId = `${id}-count`;
  const warningId = `${id}-warning`;

  return (
    <section aria-labelledby={`${id}-title`} className="grid gap-3 border-t border-line pt-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 id={`${id}-title`} className="text-lg font-bold">
          {t("title")}
        </h3>
        <Button
          variant="quiet"
          size="compact"
          onClick={() => void load()}
          disabled={!online || sending || thread === "loading"}
          className="-me-3"
        >
          <RetryIcon className="size-5 shrink-0" />
          {t("refresh")}
        </Button>
      </div>
      <p id={warningId} className="border-s-4 border-pending ps-3 text-sm font-semibold">
        {t("warning")}
      </p>
      {!online && (
        <Notice tone="offline" role="status">
          {t("offline")}
        </Notice>
      )}

      <div aria-live="polite">
        {thread === "loading" && <p className="text-muted">{t("loading")}</p>}
        {thread === "failed" && (
          <Notice tone={online ? "danger" : "offline"} role="alert">
            {t("error.load")}
          </Notice>
        )}
        {loaded?.length === 0 && <p className="text-muted">{t("empty")}</p>}
      </div>
      {loaded && loaded.length > 0 && (
        <ol className="grid gap-2" aria-label={t("title")}>
          {loaded.map((message) => (
            <li
              key={message.id}
              className={
                "grid gap-0.5 rounded-md px-3 py-2 " + (message.mine ? "ms-8 bg-accent/10" : "me-8 bg-ink/6")
              }
            >
              <p className="text-sm text-muted">
                <strong className="font-semibold text-ink">{message.mine ? t("you") : t(message.from)}</strong>
                {" · "}
                <time dateTime={message.createdAt}>{time.format(new Date(message.createdAt))}</time>
              </p>
              <p className="whitespace-pre-wrap wrap-break-word">{message.body}</p>
            </li>
          ))}
        </ol>
      )}

      {open ? (
        <form onSubmit={send} noValidate className="grid gap-2">
          <label htmlFor={`${id}-body`} className="font-semibold">
            {t("label")}
          </label>
          <textarea
            id={`${id}-body`}
            rows={3}
            maxLength={MESSAGE_MAX}
            aria-describedby={`${warningId} ${counterId}`}
            className={INPUT}
            value={draft}
            onChange={(event) => {
              setDraft(event.target.value);
              if (failure === "empty") setFailure(null);
            }}
          />
          <p id={counterId} className="text-end text-sm text-muted">
            {t("count", { count: draft.length })}
          </p>
          <div aria-live="polite">{sending && <p className="text-muted">{t("sending")}</p>}</div>
          {failure && (
            <p role="alert" className="font-semibold text-danger">
              {failure === "offline" ? t("offline") : t(`error.${failure}`)}
            </p>
          )}
          <Button
            type="submit"
            variant="primary"
            disabled={!online || sending}
            className="w-full sm:w-auto sm:justify-self-start"
          >
            <SendIcon className="size-5 shrink-0" />
            {t("send")}
          </Button>
        </form>
      ) : (
        <Notice tone="info">{t("readOnly")}</Notice>
      )}
    </section>
  );
}
