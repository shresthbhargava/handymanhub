// @vitest-environment jsdom
import { act, cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import type { MyBookingDto } from "@/lib/api/types";
import { ApiError } from "@/lib/api/errors";
import MyBookingsPage from "./page";

type Answer = (body: unknown) => unknown;
const answers = vi.hoisted(() => new Map<string, Answer>());
const services = vi.hoisted(() => ({
  api: {
    request: vi.fn(async (method: string, path: string, body?: unknown): Promise<unknown> => {
      const answer = answers.get(`${method} ${path}`);
      if (!answer) throw new TypeError("Failed to fetch");
      return answer(body);
    }),
    logout: vi.fn(async () => {}),
  },
  session: {
    load: vi.fn(async () => worker),
    loadSaved: vi.fn(async (): Promise<unknown> => undefined),
    keepSaved: vi.fn(async () => {}),
  },
  outbox: { list: vi.fn(async () => []) },
}));
const worker = vi.hoisted(() => ({ userId: 7, role: "WORKER", name: "Asha Devi", refreshToken: "r1" }));

vi.mock("@/lib/services", () => ({
  useServices: () => services,
  useStoredSession: () => worker,
  ROLE_HOME: { WORKER: "/worker/" },
}));
vi.mock("next/navigation", () => ({ useRouter: () => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }) }));
vi.mock("next/link", () => ({
  default: ({ href, children, ...rest }: { href: string; children: ReactNode }) => (
    <a href={href} {...rest}>
      {children}
    </a>
  ),
}));

const LIST = "GET /api/v1/me/bookings";
const move = (id: number) => `POST /api/v1/me/bookings/${id}/status`;
const booking = (id: number, status: MyBookingDto["status"], more: Partial<MyBookingDto> = {}): MyBookingDto => ({
  id,
  customerName: `Customer ${id}`,
  skillName: "Electrician",
  scheduledDate: "2027-01-15",
  durationDays: 1,
  address: "7 Arera Colony",
  notes: null,
  status,
  ...more,
});

const row = (id: number) => within(screen.getByText(`Customer ${id}`).closest("li") as HTMLElement);
const button = (id: number, name: string) => row(id).getByRole("button", { name }) as HTMLButtonElement;
const posts = () => services.api.request.mock.calls.filter(([method]) => method === "POST");

async function open() {
  render(<MyBookingsPage />, { wrapper: I18nProvider });
  await screen.findByText("Customer 1");
  await act(async () => {});
}

beforeEach(() => {
  answers.clear();
  // 01:00 on the 15th in India; still the 14th in UTC.
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2027-01-14T19:30:00Z") });
});

afterEach(() => {
  cleanup();
  vi.useRealTimers();
  vi.restoreAllMocks();
  vi.clearAllMocks();
  services.session.loadSaved.mockImplementation(async () => undefined);
});

describe("My bookings", () => {
  it("showsEachBookingWithOnlyTheActionsItsStatusAllows", async () => {
    answers.set(LIST, () => [
      booking(1, "PENDING"),
      booking(2, "CONFIRMED"),
      booking(3, "IN_PROGRESS"),
      booking(4, "COMPLETED"),
      booking(5, "CANCELLED"),
    ]);
    await open();

    const names = (id: number) => row(id).queryAllByRole("button").map((b) => b.textContent);
    // Messages while the job is open; gone with the address once it is over.
    expect(names(1)).toEqual([hi.bookings.accept, hi.bookings.decline, hi.messages.show]);
    expect(names(2)).toEqual([hi.bookings.start, hi.messages.show]);
    expect(names(3)).toEqual([hi.bookings.complete, hi.messages.show]);
    expect(names(4)).toEqual([]);
    expect(names(5)).toEqual([]);
    expect(row(1).getByText(hi.bookings.status.PENDING)).toBeDefined();
    expect(row(1).getByText("7 Arera Colony")).toBeDefined();
  });

  it("asksFirstAndMovesOnlyOnYes", async () => {
    let status: MyBookingDto["status"] = "PENDING";
    answers.set(LIST, () => [booking(1, status)]);
    answers.set(move(1), () => booking(1, (status = "CONFIRMED")));
    await open();

    fireEvent.click(button(1, hi.bookings.accept));
    expect(row(1).getByText(hi.bookings.confirm.CONFIRMED)).toBeDefined();
    fireEvent.click(button(1, hi.bookings.no));
    expect(posts()).toEqual([]);

    fireEvent.click(button(1, hi.bookings.accept));
    await act(async () => {
      fireEvent.click(button(1, hi.bookings.yes));
    });

    expect(posts()).toEqual([["POST", "/api/v1/me/bookings/1/status", { next: "CONFIRMED" }, expect.anything()]]);
    expect(await screen.findByRole("button", { name: hi.bookings.start })).toBeDefined();
  });

  it("sendsTheStatusEachActionStandsFor", async () => {
    for (const [from, label, next] of [
      ["PENDING", hi.bookings.decline, "CANCELLED"],
      ["CONFIRMED", hi.bookings.start, "IN_PROGRESS"],
      ["IN_PROGRESS", hi.bookings.complete, "COMPLETED"],
    ] as const) {
      answers.set(LIST, () => [booking(1, from)]);
      answers.set(move(1), () => booking(1, next));
      await open();

      fireEvent.click(button(1, label));
      await act(async () => {
        fireEvent.click(button(1, hi.bookings.yes));
      });

      expect(posts().at(-1)?.[2], label).toEqual({ next });
      cleanup();
    }
  });

  it("offersStartFromTheScheduledDateInIndia", async () => {
    answers.set(LIST, () => [booking(1, "CONFIRMED"), booking(2, "CONFIRMED", { scheduledDate: "2027-01-16" })]);
    await open();

    expect(button(1, hi.bookings.start).disabled).toBe(false);
    expect(button(2, hi.bookings.start).disabled).toBe(true);
    const date = new Intl.DateTimeFormat("hi-IN", { dateStyle: "medium", timeZone: "UTC" }).format(
      new Date("2027-01-16"),
    );
    expect(row(2).getByText(hi.bookings.notYet.replace("{date}", date))).toBeDefined();
  });

  it("showsTheSavedBookingsOfflineWithEveryActionDisabled", async () => {
    vi.spyOn(navigator, "onLine", "get").mockReturnValue(false);
    services.session.loadSaved.mockImplementation(async () => [booking(1, "PENDING")]);
    await open();

    expect(screen.getByText(hi.bookings.offline)).toBeDefined();
    expect(screen.queryByText(hi.bookings.unreachable)).toBeNull();
    expect(screen.queryByRole("button", { name: hi.bookings.retry })).toBeNull();
    expect(button(1, hi.bookings.accept).disabled).toBe(true);
    expect(button(1, hi.bookings.decline).disabled).toBe(true);
  });

  it("saysTheBookingChangedAndReloadsWhenTheServerRefuses", async () => {
    let status: MyBookingDto["status"] = "CONFIRMED";
    answers.set(LIST, () => [booking(1, status)]);
    answers.set(move(1), () => {
      status = "CANCELLED";
      throw new ApiError(409, {});
    });
    await open();

    fireEvent.click(button(1, hi.bookings.start));
    await act(async () => {
      fireEvent.click(button(1, hi.bookings.yes));
    });

    expect((await screen.findByRole("alert")).textContent).toContain(hi.bookings.error.changed);
    expect(await screen.findByText(hi.bookings.status.CANCELLED)).toBeDefined();
  });

  it("keepsTheBookingAsItWasWhenTheServerCannotBeReached", async () => {
    answers.set(LIST, () => [booking(1, "PENDING")]);
    await open();

    fireEvent.click(button(1, hi.bookings.accept));
    await act(async () => {
      fireEvent.click(button(1, hi.bookings.yes));
    });

    expect((await screen.findByRole("alert")).textContent).toContain(hi.bookings.error.network);
    expect(button(1, hi.bookings.accept).disabled).toBe(false);
  });

  // The reload after a move may fail: the phone must not go back to the old status.
  it("keepsAMoveThatSucceededWhenTheReloadFails", async () => {
    let saved: unknown;
    services.session.keepSaved.mockImplementation((async (_u: number, _p: string, data: unknown) => {
      saved = data;
    }) as () => Promise<void>);
    services.session.loadSaved.mockImplementation(async () => saved);
    answers.set(LIST, () => [booking(1, "PENDING")]);
    answers.set(move(1), () => {
      answers.delete(LIST);
      return booking(1, "CONFIRMED");
    });
    await open();

    fireEvent.click(button(1, hi.bookings.accept));
    await act(async () => {
      fireEvent.click(button(1, hi.bookings.yes));
    });

    expect(await screen.findByText(hi.bookings.status.CONFIRMED)).toBeDefined();
  });

  it("saysWhenThereAreNone", async () => {
    answers.set(LIST, () => []);
    render(<MyBookingsPage />, { wrapper: I18nProvider });

    expect(await screen.findByText(hi.bookings.empty)).toBeDefined();
  });

  // Until the reload answers, the row may still offer what was just done.
  it("staysDisabledUntilTheReloadAfterAMoveAnswers", async () => {
    let release!: (list: MyBookingDto[]) => void;
    answers.set(LIST, () => [booking(1, "PENDING"), booking(2, "PENDING")]);
    answers.set(move(1), () => {
      answers.set(LIST, () => new Promise<MyBookingDto[]>((resolve) => (release = resolve)));
      return booking(1, "CONFIRMED");
    });
    await open();

    fireEvent.click(button(1, hi.bookings.accept));
    await act(async () => {
      fireEvent.click(button(1, hi.bookings.yes));
    });

    expect(button(2, hi.bookings.accept).disabled).toBe(true);
    await act(async () => release([booking(1, "CONFIRMED"), booking(2, "PENDING")]));
    expect(button(2, hi.bookings.accept).disabled).toBe(false);
    expect(button(1, hi.bookings.start).disabled).toBe(false);
  });

  // The phone has a network, but HunarSetu does not answer: no "online" event will follow.
  it("saysItCouldNotReachTheServerAndTriesAgainOnATap", async () => {
    let saved: unknown;
    services.session.keepSaved.mockImplementation((async (_u: number, _p: string, data: unknown) => {
      saved = data;
    }) as () => Promise<void>);
    services.session.loadSaved.mockImplementation(async () => saved);
    answers.set(LIST, () => [booking(1, "PENDING"), booking(2, "PENDING")]);
    answers.set(move(1), () => {
      answers.delete(LIST);
      return booking(1, "CONFIRMED");
    });
    await open();
    expect(screen.queryByRole("button", { name: hi.bookings.retry })).toBeNull();

    fireEvent.click(button(1, hi.bookings.accept));
    await act(async () => {
      fireEvent.click(button(1, hi.bookings.yes));
    });

    expect(await screen.findByText(hi.bookings.unreachable)).toBeDefined();
    expect(screen.queryByText(hi.bookings.offline)).toBeNull();
    expect(button(2, hi.bookings.accept).disabled).toBe(true);

    answers.set(LIST, () => [booking(1, "CONFIRMED"), booking(2, "PENDING")]);
    const gets = () => services.api.request.mock.calls.filter(([method]) => method === "GET").length;
    const before = gets();
    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: hi.bookings.retry }));
    });

    expect(gets()).toBe(before + 1);
    expect(screen.queryByText(hi.bookings.unreachable)).toBeNull();
    expect(button(2, hi.bookings.accept).disabled).toBe(false);
    expect(button(1, hi.bookings.start).disabled).toBe(false);
  });

  it("disablesEveryActionUntilTheFirstAnswer", async () => {
    let release!: (list: MyBookingDto[]) => void;
    services.session.loadSaved.mockImplementation(async () => [booking(1, "PENDING")]);
    answers.set(LIST, () => new Promise<MyBookingDto[]>((resolve) => (release = resolve)));
    await open();

    expect(button(1, hi.bookings.accept).disabled).toBe(true);
    expect(button(1, hi.bookings.decline).disabled).toBe(true);
    expect(screen.queryByText(hi.bookings.sending)).toBeNull();

    await act(async () => release([booking(1, "PENDING")]));
    expect(button(1, hi.bookings.accept).disabled).toBe(false);
  });

  it("keepsNoAddressOnThePhoneOnceTheJobIsOver", async () => {
    let done = false;
    const finished = booking(1, "COMPLETED", { address: null });
    answers.set(LIST, () => [done ? finished : booking(1, "IN_PROGRESS")]);
    answers.set(move(1), () => {
      done = true;
      return finished;
    });
    await open();

    fireEvent.click(button(1, hi.bookings.complete));
    await act(async () => {
      fireEvent.click(button(1, hi.bookings.yes));
    });

    const kept = services.session.keepSaved.mock.calls.slice(1) as unknown as [number, string, MyBookingDto[]][];
    expect(kept.length).toBeGreaterThan(0);
    for (const [, , list] of kept) expect(list).toEqual([finished]);
  });
});

