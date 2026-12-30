"use client";

import { useTranslations } from "next-intl";
import { useEffect, useRef, useState, type ChangeEvent } from "react";
import { useLocale } from "@/i18n/I18nProvider";
import { EnqueueRejected, type EnqueueRejection } from "@/lib/outbox/outbox";
import { compressPhoto, PhotoTooLargeError, PhotoUnreadableError } from "@/lib/photos/compress";
import { useServices } from "@/lib/services";
import type { CatalogueTask, TaskCatalogue } from "@/lib/tasks";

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

  const alert = error && <p role="alert">⚠️ {t(`errors.${error}`)}</p>;

  if (!task) {
    return (
      <>
        <h2>{t("pickTask")}</h2>
        {trades.map((trade) => {
          const own = tasks.filter((each) => each.tradeId === trade.id);
          if (own.length === 0) return null;
          return (
            <section key={trade.id}>
              <h3>{name(trade)}</h3>
              <div className="tiles">
                {own.map((each) => (
                  <button key={each.id} type="button" onClick={() => setTask(each)}>
                    <span aria-hidden="true">🛠️</span> {name(each)}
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
      <h2>{name(task)}</h2>
      <button type="button" onClick={() => setTask(null)} disabled={saving}>
        <span aria-hidden="true">🔄</span> {t("changeTask")}
      </button>

      {bookingId !== undefined && (
        <div className="checklist">
          <label>
            <input type="checkbox" checked={agreed} onChange={(e) => setAgreed(e.target.checked)} disabled={saving} />
            {tJob("agreed")}
          </label>
        </div>
      )}
      {!mayPhotograph && <p>{tJob("agreeFirst")}</p>}

      <ul className="thumbnails">
        {photos.map((photo, i) => (
          <li key={photo.url}>
            {/* A blob on this phone: there is nothing for next/image to optimise. */}
            {/* eslint-disable-next-line @next/next/no-img-element */}
            <img src={photo.url} alt={t("photoAlt", { number: i + 1 })} />
            <button
              type="button"
              onClick={() => removePhoto(photo)}
              disabled={saving || preparing}
              aria-label={t("removePhoto", { number: i + 1 })}
            >
              <span aria-hidden="true">✖</span> {t("remove")}
            </button>
          </li>
        ))}
      </ul>

      <label className="file-button" aria-disabled={addDisabled}>
        <span aria-hidden="true">📷</span> {t("addPhoto")}
        <input
          className="visually-hidden"
          type="file"
          accept="image/*"
          capture="environment"
          onChange={addPhoto}
          disabled={addDisabled}
        />
      </label>
      {preparing && <p role="status">{t("preparing")}</p>}
      {full && <p>{t("photoLimit")}</p>}
      {photos.length === 0 && <p>{t("needPhoto")}</p>}

      <label className="note">
        {t("note")}
        <textarea
          value={note}
          onChange={(e) => setNote(e.target.value)}
          maxLength={MAX_NOTE_LENGTH}
          rows={3}
          disabled={saving}
        />
      </label>
      <p className="counter">
        {note.length}/{MAX_NOTE_LENGTH}
      </p>

      {alert}
      <button
        type="button"
        className="primary"
        onClick={save}
        disabled={saving || preparing || photos.length === 0 || !mayPhotograph}
      >
        <span aria-hidden="true">✅</span> {t(saving ? "saving" : "save")}
      </button>
    </>
  );
}
