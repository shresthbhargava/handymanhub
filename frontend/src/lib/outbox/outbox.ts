import type { IDBPDatabase } from "idb";
import type { ApiClient } from "../api/client";
import { ApiError, classify, TransientError } from "../api/errors";
import type { MediaUploadDto } from "../api/types";
import { SessionStore } from "../session/session";

export type Stage = "DRAFT_PENDING" | "PHOTOS_PENDING" | "SUBMIT_PENDING" | "DONE" | "FAILED";

export interface OutboxItem {
  id: string; // evidence UUID, generated once at capture
  ownerUserId: number; // who captured it; only this user's session drains it
  workerProfileId?: number; // set for assisted capture only
  taskId: number;
  note?: string;
  /** The finished job the photos are of; then customerAgreedToPhotos is true. */
  bookingId?: number;
  customerAgreedToPhotos?: boolean;
  deviceCapturedAt: string; // ISO, from the phone's clock; resent unchanged
  photos: { mediaId: string; bytes: number; uploaded: boolean }[]; // blobs live in the photos store
  stage: Stage;
  attempts: number;
  /** When to try again. Once DONE: when it was sent, which retention counts from. */
  nextAttemptAt: number;
  lastError?: string;
  /** How the last send failed, while the item is still to be sent. */
  lastErrorKind?: "network" | "transient";
  /** Why a FAILED item failed, where the screen has words of its own for it. */
  lastErrorCode?: FailureCode;
  createdAt: number;
}

export type FailureCode =
  | "WITHDRAWN"
  | "PHOTO_MISSING"
  | "BOOKING_TOO_OLD"
  | "BOOKING_HAS_EVIDENCE"
  | "BOOKING_CONSENT_NOT_COVERED";

/** What subscribers are told: the item being sent right now, if any. */
export type OutboxState = { activeId: string | null };

export type EnqueueInput = {
  ownerUserId: number;
  workerProfileId?: number;
  taskId: number;
  note?: string;
  bookingId?: number;
  customerAgreedToPhotos?: boolean;
  photos: Blob[];
};

type PutBytes = (
  url: string,
  blob: Blob,
  headers: Record<string, string>,
  method?: string,
) => Promise<Response>;

// The backend's limits. A capture that breaks one could never be sent.
const MAX_PHOTOS = 4;
const MAX_PHOTO_BYTES = 2_097_152;
const MAX_NOTE_LENGTH = 500;
const PHOTO_TYPE = "image/jpeg";
// So that a request lost on a bad network can't hold up the queue.
const API_TIMEOUT_MS = 30_000;
const UPLOAD_TIMEOUT_MS = 120_000;

export type EnqueueRejection =
  | "NO_PHOTOS"
  | "TOO_MANY_PHOTOS"
  | "PHOTO_EMPTY"
  | "PHOTO_TOO_LARGE"
  | "PHOTO_NOT_JPEG"
  | "NOTE_TOO_LONG";

/** The capture was not stored. The screen translates `code`. */
export class EnqueueRejected extends Error {
  constructor(readonly code: EnqueueRejection) {
    super(`Capture rejected: ${code}`);
    this.name = "EnqueueRejected";
  }
}

function rejectionOf({ photos, note }: EnqueueInput): EnqueueRejection | null {
  if (photos.length === 0) return "NO_PHOTOS";
  if (photos.length > MAX_PHOTOS) return "TOO_MANY_PHOTOS";
  for (const { size, type } of photos) {
    if (size === 0) return "PHOTO_EMPTY";
    if (size > MAX_PHOTO_BYTES) return "PHOTO_TOO_LARGE";
    if (type !== PHOTO_TYPE) return "PHOTO_NOT_JPEG";
  }
  if (note && note.length > MAX_NOTE_LENGTH) return "NOTE_TOO_LONG";
  return null;
}

const MAX_BACKOFF_MS = 5 * 60_000;
const KEEP_DONE_MS = 7 * 24 * 60 * 60_000;
const ORDER: Record<Exclude<Stage, "FAILED">, number> = {
  DRAFT_PENDING: 0,
  PHOTOS_PENDING: 1,
  SUBMIT_PENDING: 2,
  DONE: 3,
};

const photoKey = (evidenceId: string, mediaId: string) => `${evidenceId}/${mediaId}`;

/** Something on this phone is broken, so trying again cannot help. */
class UnsendableError extends Error {}

const putWithTimeout: PutBytes = async (url, blob, headers, method = "PUT") => {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), UPLOAD_TIMEOUT_MS);
  try {
    return await fetch(url, { method, body: blob, headers, signal: controller.signal });
  } finally {
    clearTimeout(timer);
  }
};

/**
 * Evidence waiting to be sent, kept in IndexedDB. Each step is recorded once the
 * server has answered it, and every step is safe to repeat, so a run can stop
 * anywhere and a later one carries on.
 */
export class Outbox {
  private readonly runs = new Map<number, Promise<void>>();
  private readonly listeners = new Set<(state: OutboxState) => void>();
  private active: string | null = null;

  constructor(
    private readonly db: () => Promise<IDBPDatabase>,
    private readonly api: ApiClient,
    private readonly now: () => number = Date.now,
    private readonly putBytes: PutBytes = putWithTimeout,
    private readonly currentUserId: () => Promise<number | null> = async () =>
      (await new SessionStore().load())?.userId ?? null,
  ) {}

  get activeId(): string | null {
    return this.active;
  }

  /** Calls cb after every change to the queue or to activeId. Returns the unsubscribe. */
  subscribe(cb: (state: OutboxState) => void): () => void {
    this.listeners.add(cb);
    return () => {
      this.listeners.delete(cb);
    };
  }

  /**
   * Stores the item and its photos together, or nothing at all. Returns the
   * evidence id. Throws EnqueueRejected for what the server would refuse.
   */
  async enqueue(capture: EnqueueInput): Promise<string> {
    const rejection = rejectionOf(capture);
    if (rejection) throw new EnqueueRejected(rejection);
    const { photos, ...input } = capture;
    const at = this.now();
    const item: OutboxItem = {
      ...input,
      id: crypto.randomUUID(),
      deviceCapturedAt: new Date(at).toISOString(),
      photos: photos.map((blob) => ({ mediaId: crypto.randomUUID(), bytes: blob.size, uploaded: false })),
      stage: "DRAFT_PENDING",
      attempts: 0,
      nextAttemptAt: at,
      createdAt: at,
    };
    const tx = (await this.db()).transaction(["outbox", "photos"], "readwrite");
    try {
      await tx.objectStore("outbox").add(item);
      for (const [i, blob] of photos.entries()) {
        await tx.objectStore("photos").add({ key: photoKey(item.id, item.photos[i].mediaId), blob });
      }
      await tx.done;
    } catch (e) {
      // A value that can't be stored throws without failing the transaction,
      // which would then commit the item without that photo.
      tx.done.catch(() => {});
      try {
        tx.abort();
      } catch {
        // Already aborted.
      }
      throw e;
    }
    this.notify();
    return item.id;
  }

  /** The owner's items, oldest first. */
  async list(ownerUserId: number): Promise<OutboxItem[]> {
    const items: OutboxItem[] = await (await this.db()).getAllFromIndex("outbox", "byOwner", ownerUserId);
    return items.sort((a, b) => a.createdAt - b.createdAt);
  }

  /**
   * Sends the owner's due items, oldest first, while that owner stays signed in.
   * Calls made during a run share it; other tabs wait their turn.
   */
  drain(ownerUserId: number): Promise<void> {
    let run = this.runs.get(ownerUserId);
    if (!run) {
      run = this.exclusively(ownerUserId, () => this.run(ownerUserId)).finally(() => {
        this.runs.delete(ownerUserId);
      });
      this.runs.set(ownerUserId, run);
    }
    return run;
  }

  /**
   * The network is back: makes the owner's items that were waiting for it due
   * now. Items the server or storage put off keep their backoff.
   */
  async wakeNetworkWaiting(ownerUserId: number): Promise<void> {
    const tx = (await this.db()).transaction("outbox", "readwrite");
    const items: OutboxItem[] = await tx.store.index("byOwner").getAll(ownerUserId);
    const woken = items.filter(
      (item) => item.stage !== "DONE" && item.stage !== "FAILED" && item.lastErrorKind === "network",
    );
    for (const item of woken) await tx.store.put({ ...item, nextAttemptAt: this.now() });
    await tx.done;
    if (woken.length > 0) this.notify();
  }

  /** Deletes a FAILED or DONE item and its photos. */
  async discard(id: string): Promise<void> {
    const tx = (await this.db()).transaction(["outbox", "photos"], "readwrite");
    const item: OutboxItem | undefined = await tx.objectStore("outbox").get(id);
    if (item && item.stage !== "FAILED" && item.stage !== "DONE") {
      await tx.done;
      throw new Error("Only failed or sent items can be discarded");
    }
    if (item) {
      await tx.objectStore("outbox").delete(id);
      for (const { mediaId } of item.photos) await tx.objectStore("photos").delete(photoKey(id, mediaId));
    }
    await tx.done;
    if (item) this.notify();
  }

  // Without Web Locks, two tabs can send the same item at once. The server
  // ignores repeats, and `advance` and `giveUpOrWait` keep the record straight.
  private async exclusively(ownerUserId: number, run: () => Promise<void>): Promise<void> {
    const locks = globalThis.navigator?.locks;
    if (!locks) return run();
    await locks.request(`hunarsetu-outbox-${ownerUserId}`, run);
  }

  private async run(ownerUserId: number): Promise<void> {
    await this.prune(ownerUserId);
    const tried = new Set<string>();
    for (;;) {
      // Read afresh each time, to include anything captured during the run.
      const next = (await this.list(ownerUserId)).find((item) => !tried.has(item.id) && this.isDue(item));
      if (!next) return;
      tried.add(next.id);
      this.setActive(next.id);
      try {
        if (!(await this.send(next.id, ownerUserId))) return;
      } finally {
        this.setActive(null);
      }
    }
  }

  private isDue({ stage, nextAttemptAt }: OutboxItem): boolean {
    if (stage === "DONE" || stage === "FAILED") return false;
    const wait = nextAttemptAt - this.now();
    // A longer wait than we ever set means the phone's clock has gone back.
    return wait <= 0 || wait > MAX_BACKOFF_MS;
  }

  /** Takes one item as far as it will go. False ends the whole run. */
  private async send(id: string, ownerUserId: number): Promise<boolean> {
    const signedIn = async () => (await this.currentUserId()) === ownerUserId;
    for (;;) {
      const item: OutboxItem | undefined = await (await this.db()).get("outbox", id);
      if (!item || item.stage === "DONE" || item.stage === "FAILED") return true;
      try {
        if (!(await this.step(item, signedIn))) return false;
      } catch (e) {
        // After a change of user the failure says nothing about the item.
        if (!(await signedIn())) return false;
        const kind = e instanceof UnsendableError ? "permanent" : classify(e);
        if (kind === "auth") return false;
        await this.giveUpOrWait(item, kind, e);
        return kind === "permanent";
      }
    }
  }

  /**
   * The next network call for an item, and the record of its success. False if
   * the owner is no longer signed in, so nothing may be sent.
   */
  private async step(item: OutboxItem, signedIn: () => Promise<boolean>): Promise<boolean> {
    const path = `/api/v1/evidence/${item.id}`;
    // The client refuses to send with anyone else's token.
    const asOwner = { asUser: item.ownerUserId, timeoutMs: API_TIMEOUT_MS };

    if (item.stage === "DRAFT_PENDING") {
      if (!(await signedIn())) return false;
      const { workerProfileId, taskId, deviceCapturedAt, note, bookingId, customerAgreedToPhotos } = item;
      const draft = { workerProfileId, taskId, deviceCapturedAt, note, bookingId, customerAgreedToPhotos };
      await this.api.request("PUT", path, draft, asOwner);
      await this.advance(item.id, "PHOTOS_PENDING");
      return true;
    }

    if (item.stage === "SUBMIT_PENDING") {
      if (!(await signedIn())) return false;
      await this.api.request("POST", `${path}/submit`, undefined, asOwner);
      await this.advance(item.id, "DONE");
      return true;
    }

    const photo = item.photos.find((p) => !p.uploaded);
    if (!photo) {
      await this.advance(item.id, "SUBMIT_PENDING");
      return true;
    }
    const stored = await (await this.db()).get("photos", photoKey(item.id, photo.mediaId));
    if (!stored) {
      // Another tab may have just sent the item and deleted its photos.
      // giveUpOrWait leaves it alone in that case.
      throw new UnsendableError("A photo is missing from this phone");
    }
    if (!(await signedIn())) return false;
    // Reserving again gives a fresh URL: the last one may have expired.
    const reservation = { mediaId: photo.mediaId, contentType: PHOTO_TYPE, bytes: photo.bytes };
    const upload = await this.api.request<MediaUploadDto>("POST", `${path}/media-uploads`, reservation, asOwner);
    if (!(await signedIn())) return false;
    const response = await this.putBytes(upload.uploadUrl, stored.blob, upload.headers, upload.method);
    // Not an ApiError: storage's 403 means an expired URL, not a refusal by the API.
    if (!response.ok) throw new TransientError(`Photo upload failed with status ${response.status}`);
    await this.update(item.id, (current) => {
      for (const p of current.photos) if (p.mediaId === photo.mediaId) p.uploaded = true;
    });
    return true;
  }

  /** Records a success. It never moves an item backwards, but does overrule FAILED. */
  private advance(id: string, stage: Exclude<Stage, "FAILED">): Promise<void> {
    return this.update(id, (item) => {
      if (item.stage !== "FAILED" && ORDER[item.stage] >= ORDER[stage]) return;
      item.stage = stage;
      clearFailure(item);
      if (stage === "DONE") item.nextAttemptAt = this.now();
    });
  }

  /** Records a failure, unless the item has moved on since the failed step began. */
  private giveUpOrWait(from: OutboxItem, kind: "network" | "transient" | "permanent", e: unknown): Promise<void> {
    return this.update(from.id, (item) => {
      if (item.stage !== from.stage) return;
      clearFailure(item);
      item.lastError = messageOf(e);
      if (kind === "permanent") {
        item.stage = "FAILED";
        const code = codeOf(e);
        if (code) item.lastErrorCode = code;
      } else {
        item.lastErrorKind = kind;
        item.attempts++;
        item.nextAttemptAt = this.now() + Math.min(2 ** item.attempts * 5_000, MAX_BACKOFF_MS);
      }
    });
  }

  /**
   * Changes the stored item in one transaction, so a discarded item stays gone.
   * A DONE item's photos are deleted with the same write.
   */
  private async update(id: string, change: (item: OutboxItem) => void): Promise<void> {
    const tx = (await this.db()).transaction(["outbox", "photos"], "readwrite");
    const item: OutboxItem | undefined = await tx.objectStore("outbox").get(id);
    if (item) {
      change(item);
      await tx.objectStore("outbox").put(item);
      if (item.stage === "DONE") {
        for (const { mediaId } of item.photos) await tx.objectStore("photos").delete(photoKey(id, mediaId));
      }
    }
    await tx.done;
    this.notify();
  }

  private async prune(ownerUserId: number): Promise<void> {
    for (const item of await this.list(ownerUserId)) {
      if (item.stage === "DONE" && this.now() - item.nextAttemptAt > KEEP_DONE_MS) await this.discard(item.id);
    }
  }

  private setActive(id: string | null): void {
    this.active = id;
    this.notify();
  }

  private notify(): void {
    this.listeners.forEach((listener) => {
      try {
        listener({ activeId: this.active });
      } catch (e) {
        // A screen's bug must not interrupt sending.
        console.error(e);
      }
    });
  }
}

function clearFailure(item: OutboxItem): void {
  delete item.lastError;
  delete item.lastErrorKind;
  delete item.lastErrorCode;
}

function codeOf(e: unknown): FailureCode | undefined {
  if (e instanceof UnsendableError) return "PHOTO_MISSING";
  if (e instanceof ApiError && e.status === 409) return CONFLICT_CODES.get(messageOf(e));
}

/** The server's 409 messages the screen has its own words for. */
const CONFLICT_CODES = new Map<string, FailureCode>([
  ["Evidence was withdrawn", "WITHDRAWN"],
  ["bookingTooOld", "BOOKING_TOO_OLD"],
  ["bookingAlreadyHasEvidence", "BOOKING_HAS_EVIDENCE"],
  ["consentDoesNotCoverBookingPhotos", "BOOKING_CONSENT_NOT_COVERED"],
]);

/** The server's message where it sent one. */
function messageOf(e: unknown): string {
  if (e instanceof ApiError) {
    const message = (e.body as { message?: unknown } | null)?.message;
    return typeof message === "string" && message ? message : `HTTP ${e.status}`;
  }
  return e instanceof Error ? e.message : String(e);
}

/** Still to be sent: neither done nor given up on. */
export const isUnsent = ({ stage }: OutboxItem): boolean => stage !== "DONE" && stage !== "FAILED";
