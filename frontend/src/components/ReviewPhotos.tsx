"use client";

import { useTranslations } from "next-intl";
import { useEffect, useRef, useState } from "react";

type Props = {
  urls: string[];
  /** Fresh URLs for the same photos, or null if they can't be had. */
  refresh: () => Promise<string[] | null>;
};

/**
 * The evidence's photos; tap one for full size. Their URLs expire after a few
 * minutes, so the first failure fetches new ones, once. A photo that fails after
 * that stays a placeholder until the person asks again.
 */
export function ReviewPhotos({ urls: first, refresh }: Props) {
  const t = useTranslations("mentor");
  const tCapture = useTranslations("capture");
  const [urls, setUrls] = useState(first);
  // Changing it loads every photo afresh, even from a URL that reads the same.
  const [round, setRound] = useState(0);
  const [failed, setFailed] = useState<ReadonlySet<number>>(new Set());
  const [retrying, setRetrying] = useState(false);
  const [zoomed, setZoomed] = useState<number | null>(null);
  const refreshed = useRef<"no" | "running" | "done">("no");

  async function reload() {
    const fresh = await refresh().catch(() => null);
    if (fresh) setUrls(fresh);
    setRound((n) => n + 1);
  }

  async function onError(index: number) {
    // Anything failing meanwhile is loaded again when the new URLs arrive.
    if (refreshed.current === "running") return;
    if (refreshed.current === "done") return setFailed((current) => new Set(current).add(index));
    refreshed.current = "running";
    await reload();
    refreshed.current = "done";
  }

  async function retry(index: number) {
    setRetrying(true);
    await reload();
    setFailed((current) => new Set([...current].filter((each) => each !== index)));
    setRetrying(false);
  }

  return (
    <>
      <ul className="thumbnails">
        {urls.map((url, i) => (
          <li key={`${round}-${i}`}>
            {failed.has(i) ? (
              <>
                <p role="alert">
                  <span aria-hidden="true">🖼️</span> {t("photoFailed", { number: i + 1 })}
                </p>
                <button type="button" onClick={() => retry(i)} disabled={retrying}>
                  <span aria-hidden="true">🔁</span> {t("retryPhoto", { number: i + 1 })}
                </button>
              </>
            ) : (
              // Labelled, or its name would take in the picture's too.
              <button
                type="button"
                className="photo"
                aria-label={t("enlarge", { number: i + 1 })}
                onClick={() => setZoomed(i)}
              >
                {/* A presigned URL: there is nothing for next/image to optimise. */}
                {/* eslint-disable-next-line @next/next/no-img-element */}
                <img src={url} alt={tCapture("photoAlt", { number: i + 1 })} onError={() => onError(i)} />
                <span aria-hidden="true">🔍</span> {t("enlarge", { number: i + 1 })}
              </button>
            )}
          </li>
        ))}
      </ul>
      {zoomed !== null && (
        <Zoomed url={urls[zoomed]} alt={tCapture("photoAlt", { number: zoomed + 1 })} close={() => setZoomed(null)} />
      )}
    </>
  );
}

/** One photo over the whole screen. The browser's own dialog traps focus and closes on Escape. */
function Zoomed({ url, alt, close }: { url: string; alt: string; close: () => void }) {
  const t = useTranslations("mentor");
  const dialog = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    const shown = dialog.current;
    // jsdom has no showModal.
    if (shown && !shown.open) shown.showModal?.();
  }, []);

  return (
    <dialog ref={dialog} className="zoom" aria-label={alt} onClose={close}>
      <button type="button" onClick={close}>
        <span aria-hidden="true">✖</span> {t("close")}
      </button>
      {/* eslint-disable-next-line @next/next/no-img-element */}
      <img src={url} alt={alt} />
    </dialog>
  );
}
