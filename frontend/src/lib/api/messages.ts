import type { ApiClient } from "./client";

/** BookingMessageResponseDto: one note on a booking, from its customer or its worker. */
export type BookingMessage = {
  id: number;
  from: "CUSTOMER" | "WORKER";
  /** Whether the signed-in user wrote it. */
  mine: boolean;
  body: string;
  createdAt: string;
};

/** The server's limit, once trimmed (BookingMessageService). */
export const MESSAGE_MAX = 500;

// Online only: a request that hangs fails like no network. Never queued in the outbox.
const TIMEOUT_MS = 30_000;

/** A booking's notes, for its customer or its worker, sent only with this user's token. */
export function bookingMessagesApi(api: ApiClient, userId: number) {
  const opts = { asUser: userId, timeoutMs: TIMEOUT_MS };
  const path = (bookingId: number) => `/api/v1/bookings/${bookingId}/messages`;
  return {
    messages: (bookingId: number) => api.request<BookingMessage[]>("GET", path(bookingId), undefined, opts),
    sendMessage: (bookingId: number, body: string) =>
      api.request<BookingMessage>("POST", path(bookingId), { body }, opts),
  };
}

export type BookingMessagesApi = ReturnType<typeof bookingMessagesApi>;
