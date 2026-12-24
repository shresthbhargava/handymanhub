export class ApiError extends Error {
  readonly status: number;
  readonly body: unknown;

  constructor(status: number, body: unknown) {
    super(`API request failed with status ${status}`);
    this.name = "ApiError";
    this.status = status;
    this.body = body;
  }
}

export type ErrorKind = "network" | "transient" | "auth" | "permanent";

/** A failure that isn't an ApiError, from a server that was reached: try again later. */
export class TransientError extends Error {}

/**
 * How to treat a failed request. Anything else that isn't an HTTP answer counts
 * as network, so queued work is retried rather than given up on.
 */
export function classify(e: unknown): ErrorKind {
  if (e instanceof TransientError) return "transient";
  if (!(e instanceof ApiError)) return "network";
  if (e.status === 401) return "auth";
  if (e.status === 408 || e.status === 429 || e.status >= 500) return "transient";
  return "permanent";
}
