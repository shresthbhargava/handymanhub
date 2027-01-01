"use client";

import { useTranslations } from "next-intl";
import { useEffect, useRef, useState } from "react";
import { Button } from "./ui/Button";
import { CloseIcon, RetryIcon, SearchIcon } from "./ui/icons";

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
      <ul className="mt-3 grid grid-cols-2 gap-3 sm:grid-cols-3">
        {urls.map((url, i) => (
          <li key={`${round}-${i}`}>
            {failed.has(i) ? (
              <div className="grid aspect-square content-center gap-3 rounded-md border-2 border-dashed border-field p-3">
                <p role="alert" className="text-sm font-semibold text-danger">
                  {t("photoFailed", { number: i + 1 })}
                </p>
                <Button variant="secondary" size="compact" onClick={() => retry(i)} disabled={retrying}>
                  <RetryIcon className="size-5 shrink-0" />
                  {t("retryPhoto", { number: i + 1 })}
                </Button>
              </div>
            ) : (
              // Labelled, or its name would take in the picture's too.
              <button
                type="button"
                aria-label={t("enlarge", { number: i + 1 })}
                onClick={() => setZoomed(i)}
                className="group grid w-full gap-1.5 rounded-md p-0 text-start text-link"
              >
                {/* A presigned URL: there is nothing for next/image to optimise. */}
                {/* eslint-disable-next-line @next/next/no-img-element */}
                <img
                  src={url}
                  alt={tCapture("photoAlt", { number: i + 1 })}
                  onError={() => onError(i)}
                  className="block aspect-square w-full rounded-md border border-line bg-ink/6 object-cover group-hover:brightness-95"
                />
                <span className="flex min-h-8 items-center gap-1.5 text-sm font-semibold underline underline-offset-4">
                  <SearchIcon className="size-4.5 shrink-0" />
                  {t("enlarge", { number: i + 1 })}
                </span>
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
    <dialog
      ref={dialog}
      aria-label={alt}
      onClose={close}
      className="ds band-dark m-0 size-full max-h-none max-w-none border-0 bg-site-slate p-2 text-limewash backdrop:bg-site-slate/80"
    >
      <div className="flex h-full flex-col gap-2">
        <Button variant="primary" onClick={close} className="self-end">
          <CloseIcon className="size-5 shrink-0" />
          {t("close")}
        </Button>
        {/* eslint-disable-next-line @next/next/no-img-element */}
        <img src={url} alt={alt} className="block min-h-0 w-full flex-1 object-contain" />
      </div>
    </dialog>
  );
}
