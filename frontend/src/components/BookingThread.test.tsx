// @vitest-environment jsdom
import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import { ApiError } from "@/lib/api/errors";
import type { BookingMessage, BookingMessagesApi } from "@/lib/api/messages";
import { BookingThread } from "./BookingThread";

const t = hi.messages;

function client(thread: BookingMessage[] = []) {
  return {
    messages: vi.fn(async () => thread),
    sendMessage: vi.fn(async (_id: number, body: string) => ({
      id: 9,
      from: "WORKER" as const,
      mine: true,
      body,
      createdAt: "2027-01-14T10:00:00Z",
    })),
  } satisfies BookingMessagesApi;
}

const online = (on: boolean) => Object.defineProperty(navigator, "onLine", { configurable: true, get: () => on });

async function show(api: BookingMessagesApi, open = true) {
  render(<BookingThread client={api} bookingId={4} open={open} />, { wrapper: I18nProvider });
  await act(async () => {});
}

async function write(text: string) {
  fireEvent.change(screen.getByLabelText(t.label), { target: { value: text } });
  await act(async () => {
    fireEvent.click(screen.getByRole("button", { name: t.send }));
  });
}

beforeEach(() => online(true));

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe("a booking's messages", () => {
  it("labelsEachSideAndRefreshesOnlyWhenAsked", async () => {
    const api = client([
      { id: 1, from: "CUSTOMER", mine: false, body: "Please bring a ladder", createdAt: "2027-01-14T09:00:00Z" },
      { id: 2, from: "WORKER", mine: true, body: "I will", createdAt: "2027-01-14T09:05:00Z" },
    ]);
    await show(api);

    const items = screen.getAllByRole("listitem");
    expect(items[0].textContent).toContain(t.CUSTOMER);
    expect(items[0].textContent).toContain("Please bring a ladder");
    expect(items[1].textContent).toContain(t.you);
    expect(screen.getByText(t.warning)).toBeDefined();
    expect(api.messages).toHaveBeenCalledTimes(1);

    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: t.refresh }));
    });
    expect(api.messages).toHaveBeenCalledTimes(2);
    expect(api.messages).toHaveBeenLastCalledWith(4);
  });

  it("countsToFiveHundredAndSendsNothingBlank", async () => {
    const api = client();
    await show(api);
    const box = screen.getByLabelText(t.label) as HTMLTextAreaElement;
    expect(box.maxLength).toBe(500);
    expect(screen.getByText("0/500")).toBeDefined();

    await write("   ");

    expect(screen.getByRole("alert").textContent).toBe(t.error.empty);
    expect(api.sendMessage).not.toHaveBeenCalled();
  });

  it.each<[string, unknown, string]>([
    ["too many", new ApiError(429, null), t.error.tooMany],
    ["closed meanwhile", new ApiError(409, null), t.error.closed],
    ["refused", new ApiError(500, null), t.error.failed],
    ["no network", new TypeError("Failed to fetch"), t.offline],
  ])("keepsTheTextAndSaysWhyWhen %s", async (_why, error, message) => {
    const api = client();
    api.sendMessage.mockRejectedValueOnce(error);
    await show(api);

    await write("Come at 9");

    expect(screen.getByRole("alert").textContent).toBe(message);
    expect((screen.getByLabelText(t.label) as HTMLTextAreaElement).value).toBe("Come at 9");
  });

  // Online only: never queued for later, as the outbox would.
  it("offlineSaysSoAndSendsNothing", async () => {
    online(false);
    const api = client();
    await show(api);

    expect(screen.getByText(t.offline)).toBeDefined();
    expect((screen.getByRole("button", { name: t.send }) as HTMLButtonElement).disabled).toBe(true);
    expect((screen.getByRole("button", { name: t.refresh }) as HTMLButtonElement).disabled).toBe(true);
    expect(api.sendMessage).not.toHaveBeenCalled();
  });

  it("aThreadThatWontLoadSaysSo", async () => {
    const api = client();
    api.messages.mockRejectedValueOnce(new ApiError(500, null));
    await show(api);

    expect(screen.getByRole("alert").textContent).toBe(t.error.load);
  });

  it("aClosedBookingIsReadOnly", async () => {
    await show(client(), false);

    expect(screen.getByText(t.readOnly)).toBeDefined();
    expect(screen.queryByLabelText(t.label)).toBeNull();
  });
});
