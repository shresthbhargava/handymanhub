"use client";

import { useTranslations } from "next-intl";
import { useEffect, useId, useRef, useState, type ChangeEvent } from "react";
import { useLocale } from "@/i18n/I18nProvider";
import { EnqueueRejected, type EnqueueRejection } from "@/lib/outbox/outbox";
import { compressPhoto, PhotoTooLargeError, PhotoUnreadableError } from "@/lib/photos/compress";
import { useServices } from "@/lib/services";
import type { CatalogueTask, TaskCatalogue } from "@/lib/tasks";
import { Button } from "./ui/Button";
import { Choice, INPUT } from "./ui/Field";
import { CameraIcon, CheckIcon, CloseIcon, WrenchIcon } from "./ui/icons";
import { Notice } from "./ui/Notice";

const MAX_PHOTOS = 4;
const MAX_NOTE_LENGTH = 500;

type Props = {
  ownerUserId: number;
  /** For assisted capture: whose work this is. */
  workerProfileId?: number;
  trades: TaskCatalogue["trades"];
  tasks: Pick<CatalogueTask, "id" | "tradeId" | "nameEn" | "nameHi">[];
  /** For photos of a finished job: it needs the customer's agreement first. */
  bookingId?: number;
  onDone: () => void;
};

type Photo = { blob: Blob; url: string };
type ErrorKey = EnqueueRejection | "unreadable" | "duplicate" | "saveFailed";

async function sameBytes(a: Blob, b: Blob): Promise<boolean> {
  if (a.size !== b.size) return false;
  const [x, y] = await Promise.all([a, b].map(async (blob) => new Uint8Array(await blob.arrayBuffer())));
  return x.every((byte, i) => byte === y[i]);
}

function errorKey(e: unknown): ErrorKey {
  if (e instanceof EnqueueRejected) return e.code;
  if (e instanceof PhotoTooLargeError) return "PHOTO_TOO_LARGE";
  if (e instanceof PhotoUnreadableError) return "unreadable";
  return "saveFailed";
}

/** Pick a task, photograph it, add a note, save. Works with no network. */
export function CaptureFlow({ ownerUserId, workerProfileId, trades, tasks, bookingId, onDone }: Props) {
  const t = useTranslations("capture");
  const tJob = useTranslations("jobPhotos");
  const { locale } = useLocale();
  const { outbox } = useServices();
  const [task, setTask] = useState<Props["tasks"][number] | null>(null);
  const [agreed, setAgreed] = useState(false);
  // No photo is taken of a customer's job until they have agreed.
  const mayPhotograph = bookingId === undefined || agreed;
  const [photos, setPhotos] = useState<Photo[]>([]);
  const [note, setNote] = useState("");
  const [error, setError] = useState<ErrorKey | null>(null);
  const [preparing, setPreparing] = useState(false);
  const [saving, setSaving] = useState(false);
  // State lags a double tap; this doesn't.
  const savingNow = useRef(false);
  // Thumbnail URLs to release, and whether there is still a screen to show one.
  const urls = useRef(new Set<string>());
  const mounted = useRef(false);
  const noteId = useId();

  useEffect(() => {
    mounted.current = true;
    const held = urls.current;
    return () => {
      mounted.current = false;
      held.forEach((url) => URL.revokeObjectURL(url));
      held.clear();
    };
  }, []);

  const name = (named: { nameHi: string; nameEn: string }) => (locale === "hi" ? named.nameHi : named.nameEn);

  async function addPhoto(event: ChangeEvent<HTMLInputElement>) {
    const input = event.currentTarget;
    const file = input.files?.[0];
    // So that choosing the same file again is a change too.
    input.value = "";
    if (!file) return;
    if (photos.length >= MAX_PHOTOS) return setError("TOO_MANY_PHOTOS");
    setError(null);
    setPreparing(true);
    try {
      const blob = await compressPhoto(file);
      // The server refuses the whole item at submit if two photos are the same.
      for (const photo of photos) if (await sameBytes(blob, photo.blob)) return setError("duplicate");
      if (!mounted.current) return;
      const url = URL.createObjectURL(blob);
      urls.current.add(url);
      setPhotos((current) => [...current, { blob, url }]);
    } catch (e) {
      setError(errorKey(e));
    } finally {
      setPreparing(false);
    }
  }

  function removePhoto({ url }: Photo) {
    URL.revokeObjectURL(url);
    urls.current.delete(url);
    setError(null);
    setPhotos((current) => current.filter((photo) => photo.url !== url));
  }

  async function save() {
    if (!task || savingNow.current) return;
    savingNow.current = true;
    setSaving(true);
    setError(null);
    try {
      await outbox.enqueue({
        ownerUserId,
        workerProfileId,
        taskId: task.id,
        note: note.trim() || undefined,
        ...(bookingId !== undefined && { bookingId, customerAgreedToPhotos: agreed }),
        photos: photos.map((photo) => photo.blob),
      });
    } catch (e) {
      console.warn("Could not save the capture", e);
      savingNow.current = false;
      setSaving(false);
      setError(errorKey(e));
      return;
    }
    // It is safe on the phone now. Sending carries on behind the next screen.
    outbox.drain(ownerUserId).catch((e) => console.warn("Sending stopped", e));
    onDone();
  }

  const alert = error && (
    <Notice tone="danger" role="alert" className="mt-5">
      {t(`errors.${error}`)}
    </Notice>
  );

  if (!task) {
    return (
      <>
        <h2 className="mt-6 text-lg font-bold">{t("pickTask")}</h2>
        {trades.map((trade) => {
          const own = tasks.filter((each) => each.tradeId === trade.id);
          if (own.length === 0) return null;
          return (
            <section key={trade.id} className="mt-5">
              <h3 className="font-body text-base font-semibold text-muted">{name(trade)}</h3>
              <div className="mt-2 grid grid-cols-2 gap-3 sm:grid-cols-3">
                {own.map((each) => (
                  <button
                    key={each.id}
                    type="button"
                    onClick={() => setTask(each)}
                    className={
                      "group flex min-h-24 flex-col items-start justify-between gap-3 rounded-lg border-2 border-line " +
                      "bg-surface p-3 text-start font-display text-lg leading-tight font-bold text-ink hover:border-ink"
                    }
                  >
                    <WrenchIcon className="size-6 shrink-0 text-muted group-hover:text-ink" />
                    {name(each)}
                  </button>
                ))}
              </div>
            </section>
          );
        })}
      </>
    );
  }

  const full = photos.length >= MAX_PHOTOS;
  const addDisabled = full || preparing || saving || !mayPhotograph;

  return (
    <>
      <div className="mt-6 flex flex-wrap items-center justify-between gap-x-4 gap-y-1 border-b border-line pb-3">
        <h2 className="text-lg font-bold">{name(task)}</h2>
        <Button variant="quiet" size="compact" onClick={() => setTask(null)} disabled={saving} className="-me-3">
          {t("changeTask")}
        </Button>
      </div>

      {bookingId !== undefined && (
        <div className="mt-4">
          <Choice type="checkbox" checked={agreed} onChange={(e) => setAgreed(e.target.checked)} disabled={saving}>
            {tJob("agreed")}
          </Choice>
        </div>
      )}
      {!mayPhotograph && (
        <Notice tone="info" className="mt-2">
          {tJob("agreeFirst")}
        </Notice>
      )}

      {photos.length > 0 && (
        <ul className="mt-5 grid grid-cols-2 gap-3">
          {photos.map((photo, i) => (
            <li key={photo.url} className="grid gap-2">
              {/* A blob on this phone: there is nothing for next/image to optimise. */}
              {/* eslint-disable-next-line @next/next/no-img-element */}
              <img
                src={photo.url}
                alt={t("photoAlt", { number: i + 1 })}
                className="block aspect-square w-full rounded-md border border-line object-cover"
              />
              <Button
                variant="secondary"
                onClick={() => removePhoto(photo)}
                disabled={saving || preparing}
                aria-label={t("removePhoto", { number: i + 1 })}
                size="compact"
                className="w-full"
              >
                <CloseIcon className="size-5 shrink-0" />
                {t("remove")}
              </Button>
            </li>
          ))}
        </ul>
      )}

      {/* A file input can't be styled: its label is the button. */}
      <label
        aria-disabled={addDisabled}
        className={
          "mt-5 flex min-h-16 w-full cursor-pointer items-center justify-center gap-3 rounded-lg border-2 border-dashed " +
          "border-ink px-4 py-2 text-lg font-semibold text-ink hover:bg-ink/5 " +
          "focus-within:outline-3 focus-within:outline-offset-3 focus-within:outline-focus " +
          "aria-disabled:cursor-not-allowed aria-disabled:border-field aria-disabled:opacity-55 aria-disabled:hover:bg-transparent"
        }
      >
        <CameraIcon className="size-6 shrink-0" />
        {t("addPhoto")}
        <input
          className="sr-only min-h-0 min-w-0"
          type="file"
          accept="image/*"
          capture="environment"
          onChange={addPhoto}
          disabled={addDisabled}
        />
      </label>
      <div className="mt-2 grid gap-1 text-sm text-muted">
        {preparing && <p role="status">{t("preparing")}</p>}
        {full && <p>{t("photoLimit")}</p>}
        {photos.length === 0 && <p>{t("needPhoto")}</p>}
      </div>

      <div className="mt-6 grid gap-1.5">
        <label htmlFor={noteId} className="font-semibold">
          {t("note")}
        </label>
        <textarea
          id={noteId}
          value={note}
          onChange={(e) => setNote(e.target.value)}
          maxLength={MAX_NOTE_LENGTH}
          rows={3}
          disabled={saving}
          aria-describedby={`${noteId}-count`}
          className={`${INPUT} resize-y`}
        />
        <p id={`${noteId}-count`} className="text-end text-sm text-muted">
          {note.length}/{MAX_NOTE_LENGTH}
        </p>
      </div>

      {alert}
      <Button
        variant="primary"
        onClick={save}
        disabled={saving || preparing || photos.length === 0 || !mayPhotograph}
        className="mt-5 min-h-14 w-full text-lg"
      >
        <CheckIcon className="size-6 shrink-0" />
        {t(saving ? "saving" : "save")}
      </Button>
    </>
  );
}
