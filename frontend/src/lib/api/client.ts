import { getAccessToken, setAccessToken, type SessionStore } from "../session/session";
import { ApiError } from "./errors";
import type { AuthResponse } from "./types";

export const API_BASE_URL = process.env.NEXT_PUBLIC_API_BASE_URL || "http://localhost:8081";

export type RequestOptions = {
  /** false for public calls: no Authorization header and no token refresh. */
  auth?: boolean;
  headers?: Record<string, string>;
};

/**
 * Calls the backend with the access token, renewing it with the refresh token
 * when it is missing or rejected. Refresh tokens rotate, so there is only ever
 * one refresh in flight.
 */
export class ApiClient {
  private refreshing: Promise<void> | null = null;
  private sessionLost: () => void = () => {};

  constructor(
    private readonly baseUrl: string,
    private readonly session: SessionStore,
    private readonly fetchImpl: typeof fetch = fetch,
  ) {}

  /** The one listener for "the user has to log in again"; a later call replaces it. */
  onSessionLost(cb: () => void): void {
    this.sessionLost = cb;
  }

  async request<T>(method: string, path: string, body?: unknown, opts: RequestOptions = {}): Promise<T> {
    const send = (token: string | null) => this.send(method, path, body, token, opts.headers);
    if (opts.auth === false) return read<T>(await send(null));

    const owner = (await this.session.load())?.userId;
    const used = getAccessToken();
    if (used) {
      const response = await send(used);
      if (response.status !== 401) return read<T>(response);
    }
    // If the token has changed since we sent it, someone else already renewed it.
    if (getAccessToken() === used) await this.refresh();
    // Never replay one user's request as another, e.g. on a shared phone.
    if ((await this.session.load())?.userId !== owner) throw new ApiError(401, null);
    return read<T>(await send(getAccessToken()));
  }

  pinLogin(phone: string, pin: string): Promise<AuthResponse> {
    return this.login("/api/v1/auth/pin-login", { phone, pin });
  }

  emailLogin(email: string, password: string): Promise<AuthResponse> {
    return this.login("/api/v1/auth/login", { email, password });
  }

  /** Always logs out on this phone; revoking on the server is best effort. */
  async logout(): Promise<void> {
    // Revoking needs an access token, which a restarted app has to fetch first.
    // Otherwise let a running refresh finish, so the newest token is revoked.
    const restarted = !getAccessToken() && (await this.session.load()) !== null;
    await (restarted ? this.refresh() : this.refreshing)?.catch(() => {});
    const stored = await this.session.load();
    const token = getAccessToken();
    // Cleared first: a slow or dead network must not leave the user logged in.
    await this.session.clear();
    if (!stored || !token) return;
    try {
      await this.send("POST", "/api/v1/auth/logout", { refreshToken: stored.refreshToken }, token);
    } catch {
      // Offline. The refresh token expires on its own.
    }
  }

  private async login(path: string, credentials: object): Promise<AuthResponse> {
    const response = await this.request<AuthResponse>("POST", path, credentials, { auth: false });
    await this.keep(response);
    return response;
  }

  private async keep({ userId, role, name, refreshToken, token }: AuthResponse): Promise<void> {
    await this.session.save({ userId, role, name, refreshToken });
    setAccessToken(token);
  }

  private refresh(): Promise<void> {
    this.refreshing ??= this.renewTokens().finally(() => {
      this.refreshing = null;
    });
    return this.refreshing;
  }

  private async renewTokens(): Promise<void> {
    const stored = await this.session.load();
    if (!stored) {
      // Notify only if we still believed we were logged in, so it happens once.
      if (getAccessToken()) {
        setAccessToken(null);
        this.sessionLost();
      }
      throw new ApiError(401, null);
    }

    const response = await this.send("POST", "/api/v1/auth/refresh", {
      refreshToken: stored.refreshToken,
    });
    // A logout or another login while we waited makes this answer irrelevant.
    if ((await this.session.load())?.refreshToken !== stored.refreshToken) {
      throw new ApiError(401, null);
    }

    try {
      await this.keep(await read<AuthResponse>(response));
    } catch (e) {
      // Only these mean the refresh token is no good. Anything else (no signal,
      // a busy server) must not log an offline worker out.
      if (!(e instanceof ApiError) || ![400, 401, 403].includes(e.status)) throw e;
      await this.session.clear();
      this.sessionLost();
      throw new ApiError(401, e.body);
    }
  }

  private send(
    method: string,
    path: string,
    body?: unknown,
    token?: string | null,
    headers?: Record<string, string>,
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
    });
  }
}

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
