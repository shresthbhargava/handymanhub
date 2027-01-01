"use client";

import { useTranslations } from "next-intl";
import { useCallback, useEffect, useState } from "react";
import { isUnsent, type OutboxItem } from "@/lib/outbox/outbox";
import { useServices } from "@/lib/services";
import { Button } from "./ui/Button";
import { SendIcon, TrashIcon } from "./ui/icons";
import { Notice } from "./ui/Notice";
import { ROW, ROWS } from "./ui/Screen";

const RETRY_MS = 30_000;
/**
 * After the network returns, the waits between further tries while an item is
 * still held up by the network: tries at 1, 3, 7 and 15 s after the first ends.
 */
const RECONNECT_RETRY_MS = [1_000, 2_000, 4_000, 8_000] as const;

/**
 * The owner's queue, and what keeps it moving: it is sent when this mounts, as
 * soon as the network returns, and every 30 s while something is waiting.
 * Opening the app or the network returning is a fresh attempt, so neither waits
 * out a backoff that the lack of network caused.
 * A phone often reports the network back before requests get through. So if
 * the try the "online" event starts fails for want of network, it is tried
 * again a few times over the next 15 s, rather than after a backoff that grew
 * while the phone was offline.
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
    // Bumped by each "online" event and by cleanup: an older round of tries stops.
    let round = 0;
    let retry: ReturnType<typeof setTimeout> | undefined;
    const waitingForNetwork = async () =>
      (await outbox.list(ownerUserId)).some((item) => isUnsent(item) && item.lastErrorKind === "network");
    // Each try starts once the last has ended, so none of them is only a call
    // that joins a run which has already tried the item.
    const reconnect = async (id: number, waits: readonly number[]) => {
      await wakeAndDrain();
      if (id !== round || waits.length === 0) return;
      const waiting = await waitingForNetwork().catch(() => false);
      // Offline again: the next "online" event starts over.
      if (id !== round || !waiting || !navigator.onLine) return;
      const [wait, ...rest] = waits;
      retry = setTimeout(() => void reconnect(id, rest), wait);
    };
    const online = () => {
      clearTimeout(retry);
      void reconnect(++round, RECONNECT_RETRY_MS);
    };
    window.addEventListener("online", online);
    const timer = setInterval(drain, RETRY_MS);
    return () => {
      round++;
      clearTimeout(retry);
      window.removeEventListener("online", online);
      clearInterval(timer);
    };
  }, [pending, outbox, ownerUserId, drain, wakeAndDrain]);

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
    // A status line under the capture button rather than a part of its own: a small heading.
    <section aria-labelledby="outbox-title" className="mt-6">
      <h2 id="outbox-title" className="font-body text-sm font-semibold text-muted">
        {t("title")}
      </h2>
      <div className="mt-1.5 grid gap-2">
        {waiting > 0 && <Notice tone="waiting">{t("pending", { count: waiting })}</Notice>}
        {sending > 0 && (
          <Notice tone="info" Icon={SendIcon}>
            {t("sending", { count: sending })}
          </Notice>
        )}
        {unsent.length === 0 && failed.length === 0 && <Notice tone="ok">{t("allSent")}</Notice>}
        {failed.length > 0 && (
          <Notice tone="danger" role="alert">
            {t("failed", { count: failed.length })}
          </Notice>
        )}
      </div>
      {failed.length > 0 && (
        <ul className={`mt-3 ${ROWS}`}>
          {failed.map((item) => (
            <li key={item.id} className={`${ROW} grid gap-2`}>
              <strong className="font-semibold">{taskName(item.taskId)}</strong>
              {/* Never lastError itself: it is English, and meant for us. */}
              <p className="text-muted">{t(`errors.${item.lastErrorCode ?? "generic"}`)}</p>
              <Button variant="secondary" onClick={() => discard(item.id)} className="justify-self-start">
                <TrashIcon className="size-5 shrink-0" />
                {t("discard")}
              </Button>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
