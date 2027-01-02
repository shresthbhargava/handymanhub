import {
  getAccessToken,
  getAccessTokenUserId,
  setAccessToken,
  type SessionStore,
} from "../session/session";
import { ApiError, classify } from "./errors";
import type { AuthResponse } from "./types";

export const API_BASE_URL = process.env.NEXT_PUBLIC_API_BASE_URL || "http://localhost:8081";

const REFRESH_PATH = "/api/v1/auth/refresh";
// Every caller waits on the one refresh, the outbox included, so a hung one must
// end. Longer than a request's own deadline: cutting a refresh off early could
// lose the rotated token.
const REFRESH_TIMEOUT_MS = 60_000;

export type RequestOptions = {
  /** false for public calls: no Authorization header and no token refresh. */
  auth?: boolean;
  /** Send only with this user's token, whoever else this phone has since logged in. */
  asUser?: number;
  headers?: Record<string, string>;
  /** Give up after this long. The request then fails like one with no network. */
  timeoutMs?: number;
};

/**
 * Calls the backend with the access token, renewing it with the refresh token
 * when it is missing or rejected. Refresh tokens rotate, so there is only ever
 * one refresh in flight.
 */
export class ApiClient {
  /** Bumped by login and logout: work started in an earlier era must not touch the session. */
  private era = 0;
  private refreshing: { era: number; promise: Promise<AuthResponse> } | null = null;
  private readonly lostListeners = new Set<() => void>();

  constructor(
    private readonly baseUrl: string,
    private readonly session: SessionStore,
    private readonly fetchImpl: typeof fetch = fetch,
  ) {}

  /** Calls cb when the user has to log in again (not on logout). Returns the unsubscribe. */
  onSessionLost(cb: () => void): () => void {
    this.lostListeners.add(cb);
    return () => {
      this.lostListeners.delete(cb);
    };
  }

  request<T>(method: string, path: string, body?: unknown, opts: RequestOptions = {}): Promise<T> {
    return this.call(method, path, body, opts, read<T>);
  }

  /** A GET whose body is a file, such as a CSV, with the same token handling as request. */
  download(path: string, opts: RequestOptions = {}): Promise<Blob> {
    return this.call("GET", path, undefined, opts, readBlob);
  }

  private async call<T>(
    method: string,
    path: string,
    body: unknown,
    opts: RequestOptions,
    read: Reader<T>,
  ): Promise<T> {
    if (opts.timeoutMs === undefined) return this.perform(method, path, body, opts, read);
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), opts.timeoutMs);
    try {
      return await this.perform(method, path, body, opts, read, controller.signal);
    } finally {
      clearTimeout(timer);
    }
  }

  private async perform<T>(
    method: string,
    path: string,
    body: unknown,
    opts: RequestOptions,
    read: Reader<T>,
    signal?: AbortSignal,
  ): Promise<T> {
    const send = (token: string | null) => this.send(method, path, body, token, opts.headers, signal);
    // A request stops waiting at its deadline, but the refresh carries on:
    // cutting it off could lose the rotated token and log the user out.
    const refresh = () => unlessAborted(this.refresh(), signal);
    if (opts.auth === false) return read(await send(null));
    if (opts.asUser !== undefined) return this.requestAs(opts.asUser, send, refresh, read);

    const owner = (await this.session.load())?.userId;
    const used = getAccessToken();
    if (used) {
      const response = await send(used);
      if (response.status !== 401) return read(response);
    }
    // If the token has changed since we sent it, someone else already renewed it.
    if (getAccessToken() === used) await refresh();
    // Never replay one user's request as another, e.g. on a shared phone.
    if ((await this.session.load())?.userId !== owner) throw new ApiError(401, null);
    return read(await send(getAccessToken()));
  }

  private async requestAs<T>(
    userId: number,
    send: (token: string) => Promise<Response>,
    refresh: () => Promise<unknown>,
    read: Reader<T>,
  ): Promise<T> {
    // Read together with no await before the send, so the owner can't change in between.
    const held = () => (getAccessTokenUserId() === userId ? getAccessToken() : null);
    const used = held();
    if (used) {
      const response = await send(used);
      if (response.status !== 401) return read(response);
    }
    // Renew only if nobody has since, and only from this user's own stored session.
    // Refusing is not a lost session, so no listener is told.
    if (held() === used) {
      if ((await this.session.load())?.userId !== userId) throw new ApiError(401, null);
      await refresh();
    }
    const token = held();
    if (!token) throw new ApiError(401, null);
    return read(await send(token));
  }

  pinLogin(phone: string, pin: string): Promise<AuthResponse> {
    return this.login("/api/v1/auth/pin-login", { phone, pin });
  }

  emailLogin(email: string, password: string): Promise<AuthResponse> {
    return this.login("/api/v1/auth/login", { email, password });
  }

  /** A customer signs themselves up, and is then signed in as after a login. */
  register(name: string, email: string, password: string): Promise<AuthResponse> {
    return this.login("/api/v1/auth/register", { name, email, password });
  }

  /**
   * Resolves as soon as this phone has forgotten the user, whatever the network
   * does. Revoking the refresh token on the server carries on in the background.
   */
  async logout(): Promise<void> {
    const token = getAccessToken();
    const running = this.refreshing?.era === this.era ? this.refreshing.promise : null;
    this.era++;
    // Read and delete are queued together, so a later login can't come between them.
    const [stored] = await Promise.all([this.session.load(), this.session.clear()]);
    if (stored) void this.revoke(stored.refreshToken, token, running);
  }

  /**
   * Best effort, using only the credentials of the user who logged out: someone
   * else may be logged in by now, so this never reads or writes the session.
   */
  private async revoke(
    refreshToken: string,
    token: string | null,
    running: Promise<AuthResponse> | null,
  ): Promise<void> {
    try {
      // A running refresh is rotating the token; without one, a restarted app
      // needs a refresh of its own to get an access token.
      const renewed = running
        ? await running.catch(() => null)
        : token
          ? null
          : await this.exchange(refreshToken);
      const latest = renewed ?? { refreshToken, token };
      if (!latest.token) return;
      await this.send("POST", "/api/v1/auth/logout", { refreshToken: latest.refreshToken }, latest.token);
    } catch {
      // Offline or refused. The refresh token expires on its own.
    }
  }

  private async login(path: string, credentials: object): Promise<AuthResponse> {
    const response = await this.request<AuthResponse>("POST", path, credentials, { auth: false });
    const token = getAccessToken();
    const tokenUserId = getAccessTokenUserId();
    const running = this.refreshing?.era === this.era ? this.refreshing.promise : null;
    const era = ++this.era;
    // Someone else signed in on this phone is logged out as logout would: their
    // saved answers go and their refresh token is revoked. Their unsent work stays.
    const stored = await this.session.load();
    if (era === this.era && stored && stored.userId !== response.userId) {
      await this.session.clear();
      // As in logout, the token held is theirs unless it is known to be someone else's.
      const theirs = tokenUserId === null || tokenUserId === stored.userId ? token : null;
      void this.revoke(stored.refreshToken, theirs, running);
    }
    await this.keep(response, era);
    return response;
  }

  /** Stores the tokens, unless a login or logout has happened since `era`. */
  private async keep({ userId, role, name, refreshToken, token, customerId }: AuthResponse, era: number): Promise<void> {
    if (era !== this.era) return;
    await this.session.save({ userId, role, name, refreshToken, ...(customerId != null && { customerId }) });
    if (era === this.era) setAccessToken(token, userId);
  }

  /** The shared refresh. A refresh left over from an earlier user is not joined. */
  private refresh(): Promise<AuthResponse> {
    if (this.refreshing?.era === this.era) return this.refreshing.promise;
    const flight = {
      era: this.era,
      promise: this.renewTokens().finally(() => {
        if (this.refreshing === flight) this.refreshing = null;
      }),
    };
    this.refreshing = flight;
    return flight.promise;
  }

  /** Resolves with the new tokens even if they are no longer wanted, so logout can revoke them. */
  private async renewTokens(): Promise<AuthResponse> {
    const era = this.era;
    const stored = await this.session.load();
    if (!stored) {
      // Notify only if we still believed we were logged in, so it happens once.
      if (getAccessToken()) {
        setAccessToken(null);
        this.notifySessionLost();
      }
      throw new ApiError(401, null);
    }
    // False once there has been a logout or another login (perhaps in another tab).
    const stillCurrent = async () =>
      (await this.session.load())?.refreshToken === stored.refreshToken && era === this.era;

    let renewed: AuthResponse;
    try {
      renewed = await this.exchange(stored.refreshToken);
    } catch (e) {
      // Only these mean the refresh token is no good. Anything else (no signal,
      // a busy server) must not log an offline worker out.
      if (!(e instanceof ApiError) || ![400, 401, 403].includes(e.status)) {
        // Nor may it pass for a refusal of the caller's request: a 404 from a
        // misrouted deploy says nothing about what was being sent.
        if (classify(e) === "permanent") throw new ApiError(503, (e as ApiError).body);
        throw e;
      }
      if (await stillCurrent()) {
        await this.session.clear();
        this.notifySessionLost();
      }
      throw new ApiError(401, e.body);
    }
    if (await stillCurrent()) await this.keep(renewed, era);
    return renewed;
  }

  /** Gives up after REFRESH_TIMEOUT_MS, failing like a request with no network. */
  private async exchange(refreshToken: string): Promise<AuthResponse> {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), REFRESH_TIMEOUT_MS);
    try {
      const response = await this.send("POST", REFRESH_PATH, { refreshToken }, null, undefined, controller.signal);
      return await read<AuthResponse>(response);
    } finally {
      clearTimeout(timer);
    }
  }

  private notifySessionLost(): void {
    this.lostListeners.forEach((listener) => listener());
  }

  private send(
    method: string,
    path: string,
    body?: unknown,
    token?: string | null,
    headers?: Record<string, string>,
    signal?: AbortSignal,
  ): Promise<Response> {
    // Not this.fetchImpl(...): browsers reject fetch called on another object.
    const fetchImpl = this.fetchImpl;
    return fetchImpl(this.baseUrl + path, {
      method,
      headers: {
        ...(body !== undefined && { "Content-Type": "application/json" }),
        ...headers,
        ...(token && { Authorization: `Bearer ${token}` }),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
      signal,
    });
  }
}

/** The promise's outcome, or the signal's reason if it aborts first. */
function unlessAborted<T>(promise: Promise<T>, signal?: AbortSignal): Promise<T> {
  if (!signal) return promise;
  return new Promise<T>((resolve, reject) => {
    const abort = () => reject(signal.reason);
    if (signal.aborted) abort();
    else signal.addEventListener("abort", abort, { once: true });
    promise.then(resolve, reject).finally(() => signal.removeEventListener("abort", abort));
  });
}

type Reader<T> = (response: Response) => Promise<T>;

/** The parsed body of a successful response (undefined if empty), else an ApiError. */
async function read<T>(response: Response): Promise<T> {
  const text = await response.text();
  if (!response.ok) throw new ApiError(response.status, parseIfJson(text));
  return (text ? JSON.parse(text) : undefined) as T;
}

function parseIfJson(text: string): unknown {
  try {
    return JSON.parse(text);
  } catch {
    return text;
  }
}

/** The body of a successful response as a Blob, else an ApiError as read gives. */
async function readBlob(response: Response): Promise<Blob> {
  if (!response.ok) return read<never>(response);
  return response.blob();
}
