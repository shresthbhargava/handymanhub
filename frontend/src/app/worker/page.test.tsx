// @vitest-environment jsdom
import "fake-indexeddb/auto";
import { cleanup, render, screen } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import ratingsLink from "@/i18n/messages/ratings/link/hi.json";
import WorkerPage from "./page";

const services = vi.hoisted(() => ({
  api: {
    request: vi.fn(async (_method: string, path: string): Promise<unknown> => {
      if (path === "/api/v1/me/skill-card") return { formulaVersion: "vci-2", experimental: true, trades: [] };
      if (path === "/api/v1/me/evidence") return [];
      if (path === "/api/v1/me/profile") return { preferredLanguage: "hi" };
      throw new TypeError("Failed to fetch");
    }),
  },
  session: {
    load: vi.fn(async () => worker),
    loadSaved: vi.fn(async () => undefined),
    keepSaved: vi.fn(async () => {}),
  },
  outbox: {
    activeId: null,
    list: vi.fn(async (): Promise<object[]> => []),
    drain: vi.fn(async () => {}),
    wakeNetworkWaiting: vi.fn(async () => {}),
    subscribe: () => () => {},
  },
}));
const worker = vi.hoisted(() => ({ userId: 7, role: "WORKER", name: "Asha", refreshToken: "r1" }));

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

afterEach(() => {
  cleanup();
  vi.unstubAllEnvs();
  vi.clearAllMocks();
});

describe("worker home", () => {
  // Private browsing, a full disk or a broken database: the outbox can't be read.
  it("showsTheSkillCardAndMyWorkWhenTheOutboxCannotBeRead", async () => {
    services.outbox.list.mockRejectedValue(new DOMException("unavailable", "InvalidStateError"));

    render(<WorkerPage />, { wrapper: I18nProvider });

    expect(await screen.findByText(hi.results.empty)).toBeDefined();
    expect(await screen.findByText(hi.score.notEnough)).toBeDefined();
    expect((await screen.findByRole("alert")).textContent).toContain(hi.outbox.readFailed);
    expect(services.api.request).toHaveBeenCalledWith("GET", "/api/v1/me/skill-card", undefined, expect.anything());
  });

  it("showsTheOutboxOnceItIsRead", async () => {
    services.outbox.list.mockResolvedValue([]);

    render(<WorkerPage />, { wrapper: I18nProvider });

    expect(await screen.findByText(hi.outbox.allSent)).toBeDefined();
    expect(await screen.findByText(hi.results.empty)).toBeDefined();
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("linksToFinishedJobPhotosOnlyWhenBookingsAreOn", async () => {
    services.outbox.list.mockResolvedValue([]);
    vi.stubEnv("NEXT_PUBLIC_BOOKINGS_ENABLED", "true");
    render(<WorkerPage />, { wrapper: I18nProvider });
    const link = await screen.findByRole("link", { name: hi.jobPhotos.title });
    expect(link.getAttribute("href")).toBe("/worker/photos/");

    cleanup();
    vi.stubEnv("NEXT_PUBLIC_BOOKINGS_ENABLED", "false");
    render(<WorkerPage />, { wrapper: I18nProvider });
    await screen.findByText(hi.results.empty);
    expect(screen.queryByRole("link", { name: hi.jobPhotos.title })).toBeNull();
  });

  it("linksToCustomerRatingsOnlyWhenBookingsAreOn", async () => {
    services.outbox.list.mockResolvedValue([]);
    vi.stubEnv("NEXT_PUBLIC_BOOKINGS_ENABLED", "true");
    render(<WorkerPage />, { wrapper: I18nProvider });
    const link = await screen.findByRole("link", { name: ratingsLink.workerHome });
    expect(link.getAttribute("href")).toBe("/worker/feedback/");

    cleanup();
    vi.stubEnv("NEXT_PUBLIC_BOOKINGS_ENABLED", "false");
    render(<WorkerPage />, { wrapper: I18nProvider });
    await screen.findByText(hi.results.empty);
    expect(screen.queryByRole("link", { name: ratingsLink.workerHome })).toBeNull();
  });

  it("linksToMyPassportWhenPassportsAreOn", async () => {
    vi.stubEnv("NEXT_PUBLIC_PASSPORT_ENABLED", "true");
    services.outbox.list.mockResolvedValue([]);

    render(<WorkerPage />, { wrapper: I18nProvider });

    const link = await screen.findByRole("link", { name: hi.passport.title });
    expect(link.getAttribute("href")).toBe("/worker/passport/");
  });

  // The pilot's build: no way in until a consent version covers passports.
  it("hasNoPassportLinkWhenPassportsAreOff", async () => {
    for (const value of [undefined, "false"]) {
      vi.stubEnv("NEXT_PUBLIC_PASSPORT_ENABLED", value);
      services.outbox.list.mockResolvedValue([]);

      render(<WorkerPage />, { wrapper: I18nProvider });

      expect(await screen.findByText(hi.outbox.allSent)).toBeDefined();
      expect(screen.queryByRole("link", { name: hi.passport.title })).toBeNull();
      cleanup();
    }
  });

  it("linksToMyBookingsWhenBookingsAreOn", async () => {
    vi.stubEnv("NEXT_PUBLIC_BOOKINGS_ENABLED", "true");
    services.outbox.list.mockResolvedValue([]);

    render(<WorkerPage />, { wrapper: I18nProvider });

    const link = await screen.findByRole("link", { name: hi.bookings.title });
    expect(link.getAttribute("href")).toBe("/worker/bookings/");
  });

  // The pilot's build: its bookings are only ever created by an admin.
  it("hasNoBookingsLinkWhenBookingsAreOff", async () => {
    for (const value of [undefined, "", "false", "TRUE", "1"]) {
      vi.stubEnv("NEXT_PUBLIC_BOOKINGS_ENABLED", value);
      services.outbox.list.mockResolvedValue([]);

      render(<WorkerPage />, { wrapper: I18nProvider });

      expect(await screen.findByText(hi.outbox.allSent)).toBeDefined();
      expect(screen.queryByRole("link", { name: hi.bookings.title }), String(value)).toBeNull();
      cleanup();
    }
  });

  const consentAnswers = (answer: () => unknown) =>
    services.api.request.mockImplementation(async (_method: string, path: string) => {
      if (path === "/api/v1/me/consent") return answer();
      if (path === "/api/v1/me/skill-card") return { formulaVersion: "vci-2", experimental: true, trades: [] };
      if (path === "/api/v1/me/evidence") return [];
      if (path === "/api/v1/me/profile") return { preferredLanguage: "hi" };
      throw new TypeError("Failed to fetch");
    });
  const consent = (activeVersion: string | null, upToDate: boolean) => () => ({
    activeVersion,
    currentVersion: "consent-v2",
    upToDate,
  });

  it("offersTheNewConsentToAWorkerWhoIsBehindWithoutBlockingCapture", async () => {
    services.outbox.list.mockResolvedValue([]);
    consentAnswers(consent("consent-v1", false));

    render(<WorkerPage />, { wrapper: I18nProvider });

    const card = await screen.findByRole("link", { name: hi.consent.title });
    expect(card.getAttribute("href")).toBe("/worker/consent/");
    expect(screen.getByRole("link", { name: hi.capture.title }).getAttribute("href")).toBe("/worker/capture/");
  });

  // Up to date, no consent to replace, or no answer: nothing to offer.
  it("hasNoConsentCardOtherwise", async () => {
    const answers = [
      consent("consent-v2", true),
      consent(null, false),
      () => {
        throw new TypeError("Failed to fetch");
      },
    ];
    for (const answer of answers) {
      services.outbox.list.mockResolvedValue([]);
      consentAnswers(answer);

      render(<WorkerPage />, { wrapper: I18nProvider });

      expect(await screen.findByText(hi.results.empty)).toBeDefined();
      expect(services.api.request).toHaveBeenCalledWith("GET", "/api/v1/me/consent", undefined, expect.anything());
      expect(screen.queryByRole("link", { name: hi.consent.title })).toBeNull();
      cleanup();
    }
  });
});
