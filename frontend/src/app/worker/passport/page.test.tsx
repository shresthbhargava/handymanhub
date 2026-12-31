// @vitest-environment jsdom
import { act, cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import { ApiError } from "@/lib/api/errors";
import MyPassportPage from "./page";

const issued = { token: "aGVhZGVy.cGF5bG9hZA.c2ln", pid: "AAECAwQFBgcICQoLDA0ODw", expiresAt: "2027-03-30T06:30:00Z" };
const newer = { token: "bmV3.bmV3.bmV3", pid: "BBECAwQFBgcICQoLDA0ODw", expiresAt: "2027-04-01T06:30:00Z" };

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

const fill = (text: string, values: Record<string, string>) =>
  Object.entries(values).reduce((t, [k, v]) => t.replace(`{${k}}`, v), text);
const date = (iso: string) =>
  new Intl.DateTimeFormat("hi-IN", { dateStyle: "medium", timeZone: "Asia/Kolkata" }).format(new Date(iso));
const qr = () => screen.queryByRole("img", { name: hi.passport.qrLabel });
const button = (name: string) => screen.getByRole("button", { name }) as HTMLButtonElement;
const link = (token: string) => `${window.location.origin}/verify/#${token}`;

function offline() {
  vi.spyOn(navigator, "onLine", "get").mockReturnValue(false);
}

async function open() {
  render(<MyPassportPage />, { wrapper: I18nProvider });
  // The kept passport has been read.
  await screen.findByRole("button", { name: /पासपोर्ट बनाएँ/ });
  await act(async () => {});
}

beforeEach(() => {
  answers.clear();
  answers.set("POST /api/v1/passport/status", () => ({ status: "current" }));
  vi.stubEnv("NEXT_PUBLIC_PASSPORT_ENABLED", "true");
  vi.useFakeTimers({ toFake: ["Date"], now: new Date("2027-01-15T00:00:00Z") });
});

afterEach(() => {
  cleanup();
  vi.unstubAllEnvs();
  vi.useRealTimers();
  vi.restoreAllMocks();
  vi.clearAllMocks();
  services.session.loadSaved.mockImplementation(async () => undefined);
  localStorage.clear();
});

// Off on the pilot server until a consent version covers sharing a passport.
describe("My passport when passports are off in this build", () => {
  for (const value of [undefined, "", "false", "TRUE", "1"]) {
    it(`saysTheyAreNotAvailableAndOffersNothingWhenTheSwitchIs${String(value)}`, async () => {
      vi.stubEnv("NEXT_PUBLIC_PASSPORT_ENABLED", value);
      services.session.loadSaved.mockImplementation(async () => issued);

      render(<MyPassportPage />, { wrapper: I18nProvider });

      expect(await screen.findByText(hi.passport.error.not_available)).toBeDefined();
      expect(screen.getByRole("heading", { level: 1, name: hi.passport.title })).toBeDefined();
      await act(async () => {});
      expect(screen.queryByRole("button", { name: /पासपोर्ट/ })).toBeNull();
      expect(screen.queryByText(hi.passport.about.who)).toBeNull();
      expect(screen.queryByText(hi.passport.about.shows)).toBeNull();
      expect(qr()).toBeNull();
      expect(services.session.loadSaved).not.toHaveBeenCalled();
      expect(services.api.request).not.toHaveBeenCalled();
    });
  }
});

describe("My passport", () => {
  it("saysWhatAPassportShowsAndWhoCanSeeItWithTheExperimentalLabel", async () => {
    await open();

    expect(screen.getByRole("heading", { level: 1, name: hi.passport.title })).toBeDefined();
    expect(screen.getByText(hi.passport.about.shows)).toBeDefined();
    expect(screen.getByText(hi.passport.about.who)).toBeDefined();
    expect(screen.getByText(hi.score.experimental, { exact: false })).toBeDefined();
    expect(button(hi.passport.issue).disabled).toBe(false);
    expect(qr()).toBeNull();
  });

  // The server ends every open passport, whether or not this phone kept one.
  it("passportsCanBeMadeNotCurrentWithNoneKeptHere", async () => {
    answers.set("POST /api/v1/me/passport/revoke", () => undefined);
    await open();

    fireEvent.click(button(hi.passport.revoke));
    fireEvent.click(within(screen.getByRole("group", { name: hi.passport.revoke })).getByRole("button", { name: hi.passport.confirm.yes }));

    expect(await screen.findByText(hi.passport.revoked)).toBeDefined();
    expect(services.api.request).toHaveBeenCalledWith("POST", "/api/v1/me/passport/revoke", undefined, expect.objectContaining({ asUser: 7 }));
  });

  it("offlineWithNoneKeptThereIsNothingToMakeNotCurrent", async () => {
    offline();
    await open();

    expect(screen.queryByRole("button", { name: hi.passport.revoke })).toBeNull();
  });

  // A passport expires at 00:00 IST (it carries the issue day only): "valid
  // until" names the last day it is valid, not the day it has already ended.
  it("validUntilIsTheLastDayItIsValid", async () => {
    answers.set("POST /api/v1/me/passport", () => ({ ...issued, expiresAt: "2027-04-14T18:30:00Z" }));
    await open();

    fireEvent.click(button(hi.passport.issue));

    await screen.findByRole("img", { name: hi.passport.qrLabel });
    expect(screen.getByText(fill(hi.passport.validUntil, { date: date("2027-04-14T12:00:00Z") }))).toBeDefined();
    expect(screen.queryByText(fill(hi.passport.validUntil, { date: date("2027-04-14T18:30:00Z") }))).toBeNull();
  });

  it("issuingShowsTheQrCodeAndExpiryAndKeepsThePassportForThisUser", async () => {
    answers.set("POST /api/v1/me/passport", () => issued);
    await open();

    fireEvent.click(button(hi.passport.issue));

    const code = await screen.findByRole("img", { name: hi.passport.qrLabel });
    expect(code.tagName.toLowerCase()).toBe("svg");
    expect(code.querySelector("path")?.getAttribute("d")).toMatch(/^M\d+ \d+h\d+v1h-\d+z/);
    expect(screen.getByText(fill(hi.passport.validUntil, { date: date(issued.expiresAt) }))).toBeDefined();
    expect(services.api.request).toHaveBeenCalledWith("POST", "/api/v1/me/passport", { name: "FULL" }, expect.objectContaining({ asUser: 7 }));
    expect(services.session.keepSaved).toHaveBeenCalledWith(7, "passport", issued);
    expect(button(hi.passport.issueAgain)).toBeDefined();
  });

  it("issuesWithTheFirstNameOnlyWhenChosen", async () => {
    answers.set("POST /api/v1/me/passport", () => issued);
    await open();

    expect(screen.getByLabelText(fill(hi.passport.name.full, { name: "Asha Devi" }))).toBeDefined();
    fireEvent.click(screen.getByLabelText(fill(hi.passport.name.first, { name: "Asha" })));
    fireEvent.click(button(hi.passport.issue));

    await screen.findByRole("img", { name: hi.passport.qrLabel });
    expect(services.api.request).toHaveBeenCalledWith("POST", "/api/v1/me/passport", { name: "FIRST" }, expect.anything());
  });

  it("aFullNameOver30CharactersPreselectsTheFirstNameAndSaysWhy", async () => {
    worker.name = "Rameshwar Prasad Vishwakarma Raju";
    answers.set("POST /api/v1/me/passport", () => issued);
    try {
      await open();

      const full = screen.getByLabelText(fill(hi.passport.name.full, { name: worker.name })) as HTMLInputElement;
      const first = screen.getByLabelText(fill(hi.passport.name.first, { name: "Rameshwar" })) as HTMLInputElement;
      expect(full.disabled).toBe(true);
      expect(first.checked).toBe(true);
      expect(screen.getByText(hi.passport.name.tooLong)).toBeDefined();

      fireEvent.click(button(hi.passport.issue));
      await screen.findByRole("img", { name: hi.passport.qrLabel });
      expect(services.api.request).toHaveBeenCalledWith("POST", "/api/v1/me/passport", { name: "FIRST" }, expect.anything());
    } finally {
      worker.name = "Asha Devi";
    }
  });

  it("aShortFullNameCanBeChosenAndSaysNothingAboutLength", async () => {
    await open();

    expect((screen.getByLabelText(fill(hi.passport.name.full, { name: "Asha Devi" })) as HTMLInputElement).checked).toBe(true);
    expect(screen.queryByText(hi.passport.name.tooLong)).toBeNull();
  });

  it("a400AsksThePilotTeamToCheckTheName", async () => {
    answers.set("POST /api/v1/me/passport", () => {
      throw new ApiError(400, { message: "A passport name has at most 30 characters" });
    });
    await open();

    fireEvent.click(button(hi.passport.issue));

    expect((await screen.findByRole("alert")).textContent).toContain(hi.passport.error.name);
  });

  for (const [status, failure] of [
    [409, "no_trades"],
    [403, "no_consent"],
    [503, "no_keys"],
    [404, "not_available"],
  ] as const) {
    it(`a${status}SaysWhyNoPassportWasIssued`, async () => {
      answers.set("POST /api/v1/me/passport", () => {
        throw new ApiError(status, null);
      });
      await open();

      fireEvent.click(button(hi.passport.issue));

      const alert = await screen.findByRole("alert");
      expect(alert.textContent).toContain(hi.passport.error[failure]);
      // Not also inside the polite region, where it would be said twice.
      expect(alert.closest("[aria-live]")).toBeNull();
      expect(qr()).toBeNull();
      expect(services.session.keepSaved).not.toHaveBeenCalled();
    });
  }

  it("saysWhenTheConsentDoesNotCoverAPassport", async () => {
    answers.set("POST /api/v1/me/passport", () => {
      throw new ApiError(409, { message: "consentDoesNotCoverPassports" });
    });
    await open();

    fireEvent.click(button(hi.passport.issue));

    expect((await screen.findByRole("alert")).textContent).toContain(hi.passport.error.consent_not_covered);
  });

  it("theKeptPassportShowsAtOnceAndANewOneReplacesIt", async () => {
    services.session.loadSaved.mockImplementation(async () => issued);
    answers.set("POST /api/v1/me/passport", () => newer);
    await open();

    expect(services.session.loadSaved).toHaveBeenCalledWith(7, "passport");
    expect(qr()).not.toBeNull();
    const before = qr()!.querySelector("path")!.getAttribute("d");
    expect(screen.getByText(hi.passport.issueHint)).toBeDefined();

    fireEvent.click(button(hi.passport.issueAgain));

    await vi.waitFor(() => expect(qr()!.querySelector("path")!.getAttribute("d")).not.toBe(before));
    expect(screen.getByText(fill(hi.passport.validUntil, { date: date(newer.expiresAt) }))).toBeDefined();
    expect(services.session.keepSaved).toHaveBeenCalledWith(7, "passport", newer);
  });

  it("offlineTheKeptPassportShowsWithANoteAndNothingCanBeChanged", async () => {
    offline();
    services.session.loadSaved.mockImplementation(async () => issued);
    await open();

    expect(qr()).not.toBeNull();
    expect(screen.getByText(hi.passport.offline.kept)).toBeDefined();
    expect(button(hi.passport.issueAgain).disabled).toBe(true);
    expect(button(hi.passport.revoke).disabled).toBe(true);
    // Its status can't be asked without a network.
    expect(services.api.request).not.toHaveBeenCalled();
  });

  it("offlineWithNoKeptPassportSaysThatIssuingNeedsInternet", async () => {
    offline();
    await open();

    expect(screen.getByText(hi.passport.offline.none)).toBeDefined();
    expect(button(hi.passport.issue).disabled).toBe(true);
  });

  it("goingOfflineDisablesTheButtons", async () => {
    services.session.loadSaved.mockImplementation(async () => issued);
    await open();
    expect(button(hi.passport.issueAgain).disabled).toBe(false);

    offline();
    await act(async () => window.dispatchEvent(new Event("offline")));

    expect(button(hi.passport.issueAgain).disabled).toBe(true);
    expect(screen.getByText(hi.passport.offline.kept)).toBeDefined();
  });

  it("makingPassportsNotCurrentAsksFirst", async () => {
    services.session.loadSaved.mockImplementation(async () => issued);
    answers.set("POST /api/v1/me/passport/revoke", () => undefined);
    await open();

    fireEvent.click(button(hi.passport.revoke));
    const confirm = screen.getByRole("group", { name: hi.passport.revoke });
    expect(within(confirm).getByText(hi.passport.confirm.text)).toBeDefined();
    fireEvent.click(within(confirm).getByRole("button", { name: hi.passport.confirm.no }));
    expect(screen.queryByRole("group", { name: hi.passport.revoke })).toBeNull();
    expect(services.api.request).not.toHaveBeenCalledWith("POST", "/api/v1/me/passport/revoke", undefined, expect.anything());

    fireEvent.click(button(hi.passport.revoke));
    fireEvent.click(button(hi.passport.confirm.yes));

    expect(await screen.findByText(hi.passport.revoked)).toBeDefined();
    expect(services.api.request).toHaveBeenCalledWith("POST", "/api/v1/me/passport/revoke", undefined, expect.objectContaining({ asUser: 7 }));
    expect(qr()).toBeNull();
    // Nothing kept to show offline later as if it were current.
    expect(services.session.keepSaved).toHaveBeenCalledWith(7, "passport", null);
  });

  it("aFailedRevokeKeepsThePassportAndSaysWhy", async () => {
    services.session.loadSaved.mockImplementation(async () => issued);
    await open();

    fireEvent.click(button(hi.passport.revoke));
    fireEvent.click(button(hi.passport.confirm.yes));

    expect((await screen.findByRole("alert")).textContent).toContain(hi.passport.error.network);
    expect(qr()).not.toBeNull();
    expect(services.session.keepSaved).not.toHaveBeenCalled();
  });

  it("aKeptPassportTheServerSaysIsNotCurrentIsNotShown", async () => {
    services.session.loadSaved.mockImplementation(async () => issued);
    answers.set("POST /api/v1/passport/status", () => ({ status: "not_current" }));
    await open();

    expect(await screen.findByText(hi.passport.notCurrent)).toBeDefined();
    expect(qr()).toBeNull();
    expect(services.api.request).toHaveBeenCalledWith("POST", "/api/v1/passport/status", { pid: issued.pid }, expect.objectContaining({ auth: false }));
    expect(services.session.keepSaved).toHaveBeenCalledWith(7, "passport", null);
  });

  // Only a clear "not_current" hides a kept passport: no answer is not an answer.
  for (const [what, answer] of [
    ["Throws", () => Promise.reject(new TypeError("Failed to fetch"))],
    ["Answers500", () => Promise.reject(new ApiError(500, null))],
    ["Answers404", () => Promise.reject(new ApiError(404, null))],
  ] as const) {
    it(`aKeptPassportStaysWhenTheStatusCall${what}`, async () => {
      services.session.loadSaved.mockImplementation(async () => issued);
      answers.set("POST /api/v1/passport/status", answer);
      await open();
      await vi.waitFor(() =>
        expect(services.api.request).toHaveBeenCalledWith("POST", "/api/v1/passport/status", { pid: issued.pid }, expect.anything()),
      );
      await act(async () => {});

      expect(qr()).not.toBeNull();
      expect(services.session.keepSaved).not.toHaveBeenCalledWith(7, "passport", null);
      expect(screen.queryByText(hi.passport.notCurrent)).toBeNull();
    });
  }

  it("anExpiredKeptPassportIsNotShown", async () => {
    services.session.loadSaved.mockImplementation(async () => ({ ...issued, expiresAt: "2027-01-01T00:00:00Z" }));
    await open();

    expect(screen.getByText(fill(hi.passport.expired, { date: date("2027-01-01T00:00:00Z") }))).toBeDefined();
    expect(qr()).toBeNull();
  });

  it("sharingUsesTheWebShareApiWithTheVerifyLink", async () => {
    const share = vi.fn(async () => {});
    Object.defineProperty(navigator, "share", { value: share, configurable: true });
    services.session.loadSaved.mockImplementation(async () => issued);
    await open();

    fireEvent.click(button(hi.passport.share));

    await vi.waitFor(() => expect(share).toHaveBeenCalledWith({ url: link(issued.token) }));
    Reflect.deleteProperty(navigator, "share");
  });

  it("withoutWebShareTheLinkIsCopied", async () => {
    const writeText = vi.fn(async () => {});
    Object.defineProperty(navigator, "clipboard", { value: { writeText }, configurable: true });
    services.session.loadSaved.mockImplementation(async () => issued);
    await open();

    fireEvent.click(button(hi.passport.share));

    expect(await screen.findByText(hi.passport.copied)).toBeDefined();
    expect(writeText).toHaveBeenCalledWith(link(issued.token));
    Reflect.deleteProperty(navigator, "clipboard");
  });

  it("whenTheLinkCannotBeCopiedItIsShownToCopyByHand", async () => {
    Object.defineProperty(navigator, "clipboard", {
      value: { writeText: vi.fn(async () => Promise.reject(new Error("denied"))) },
      configurable: true,
    });
    services.session.loadSaved.mockImplementation(async () => issued);
    await open();

    fireEvent.click(button(hi.passport.share));

    expect(await screen.findByText(hi.passport.copyFailed)).toBeDefined();
    expect((screen.getByLabelText(hi.passport.linkLabel) as HTMLInputElement).value).toBe(link(issued.token));
    Reflect.deleteProperty(navigator, "clipboard");
  });

  // The share sheet was closed: nothing more to do, and nothing was copied.
  it("aCancelledShareSheetNeitherCopiesNorSaysSo", async () => {
    const share = vi.fn(async () => Promise.reject(new DOMException("cancelled", "AbortError")));
    const writeText = vi.fn(async () => {});
    Object.defineProperty(navigator, "share", { value: share, configurable: true });
    Object.defineProperty(navigator, "clipboard", { value: { writeText }, configurable: true });
    services.session.loadSaved.mockImplementation(async () => issued);
    await open();

    fireEvent.click(button(hi.passport.share));
    await vi.waitFor(() => expect(share).toHaveBeenCalled());
    await act(async () => {});

    expect(writeText).not.toHaveBeenCalled();
    expect(screen.queryByText(hi.passport.copied)).toBeNull();
    expect(screen.queryByLabelText(hi.passport.linkLabel)).toBeNull();
    Reflect.deleteProperty(navigator, "share");
    Reflect.deleteProperty(navigator, "clipboard");
  });

  it("theLinkCanBeShownAsTextToCopy", async () => {
    services.session.loadSaved.mockImplementation(async () => issued);
    await open();
    const show = button(hi.passport.showLink);
    expect(show.getAttribute("aria-expanded")).toBe("false");
    expect(screen.queryByLabelText(hi.passport.linkLabel)).toBeNull();

    fireEvent.click(show);

    expect(show.getAttribute("aria-expanded")).toBe("true");
    expect((screen.getByLabelText(hi.passport.linkLabel) as HTMLInputElement).value).toBe(link(issued.token));
    fireEvent.click(show);
    expect(screen.queryByLabelText(hi.passport.linkLabel)).toBeNull();
  });
});
