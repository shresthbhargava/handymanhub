"use client";

import { useTranslations } from "next-intl";
import { useCallback, useEffect, useState } from "react";
import { isUnsent, type OutboxItem } from "@/lib/outbox/outbox";
import { useServices } from "@/lib/services";

const RETRY_MS = 30_000;

/**
 * The owner's queue, and what keeps it moving: it is sent when this mounts, as
 * soon as the network returns, and every 30 s while something is waiting.
 * Opening the app or the network returning is a fresh attempt, so neither waits
 * out a backoff that the lack of network caused.
 * items is undefined until it has been read.
 */
export function useOutbox(ownerUserId: number) {
  const { outbox } = useServices();
  const [items, setItems] = useState<OutboxItem[]>();
  const [activeId, setActiveId] = useState<string | null>(null);
  // True while the last attempt to read the outbox failed (e.g. IndexedDB refused).
  const [unreadable, setUnreadable] = useState(false);
  const pending = items?.some(isUnsent) ?? false;

  const drain = useCallback(
    () => outbox.drain(ownerUserId).catch((e) => console.warn("Sending stopped", e)),
    [outbox, ownerUserId],
  );
  const wakeAndDrain = useCallback(
    () =>
      outbox
        .wakeNetworkWaiting(ownerUserId)
        .catch((e) => console.warn("Could not wake the outbox", e))
        .then(drain),
    [outbox, ownerUserId, drain],
  );

  useEffect(() => {
    let mounted = true;
    const read = () => {
      setActiveId(outbox.activeId);
      outbox.list(ownerUserId).then(
        (list) => {
          if (!mounted) return;
          setItems(list);
          setUnreadable(false);
        },
        (e) => {
          console.warn("Could not read the outbox", e);
          if (mounted) setUnreadable(true);
        },
      );
    };
    const unsubscribe = outbox.subscribe(read);
    read();
    void wakeAndDrain();
    return () => {
      mounted = false;
      unsubscribe();
    };
  }, [outbox, ownerUserId, wakeAndDrain]);

  useEffect(() => {
    if (!pending) return;
    const online = () => void wakeAndDrain();
    window.addEventListener("online", online);
    const timer = setInterval(drain, RETRY_MS);
    return () => {
      window.removeEventListener("online", online);
      clearInterval(timer);
    };
  }, [pending, drain, wakeAndDrain]);

  return { items, activeId, unreadable };
}

type Props = {
  items: OutboxItem[];
  activeId: string | null;
  taskName: (taskId: number) => string;
};

/** What is still on this phone: waiting, being sent, or refused. */
export function OutboxStatus({ items, activeId, taskName }: Props) {
  const t = useTranslations("outbox");
  const { outbox } = useServices();
  const unsent = items.filter(isUnsent);
  const sending = unsent.filter((item) => item.id === activeId).length;
  const waiting = unsent.length - sending;
  const failed = items.filter((item) => item.stage === "FAILED");

  function discard(id: string) {
    if (!window.confirm(t("discardConfirm"))) return;
    outbox.discard(id).catch((e) => console.warn("Could not delete the item", e));
  }

  return (
    <section aria-labelledby="outbox-title">
      <h2 id="outbox-title">{t("title")}</h2>
      {waiting > 0 && (
        <p>
          <span aria-hidden="true">⏳</span> {t("pending", { count: waiting })}
        </p>
      )}
      {sending > 0 && (
        <p>
          <span aria-hidden="true">📤</span> {t("sending", { count: sending })}
        </p>
      )}
      {unsent.length === 0 && failed.length === 0 && (
        <p>
          <span aria-hidden="true">✅</span> {t("allSent")}
        </p>
      )}
      {failed.length > 0 && (
        <>
          <p role="alert">
            <span aria-hidden="true">⚠️</span> {t("failed", { count: failed.length })}
          </p>
          <ul className="rows">
            {failed.map((item) => (
              <li key={item.id}>
                <strong>{taskName(item.taskId)}</strong>
                {/* Never lastError itself: it is English, and meant for us. */}
                <p>{t(`errors.${item.lastErrorCode ?? "generic"}`)}</p>
                <button type="button" onClick={() => discard(item.id)}>
                  <span aria-hidden="true">🗑️</span> {t("discard")}
                </button>
              </li>
            ))}
          </ul>
        </>
      )}
    </section>
  );
}
