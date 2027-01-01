// @vitest-environment jsdom
import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import { ApiError } from "@/lib/api/errors";
import ConsentPage from "./page";

type Answer = (body: unknown) => unknown;
const answers = vi.hoisted(() => new Map<string, Answer>());
const router = vi.hoisted(() => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }));
const services = vi.hoisted(() => ({
  api: {
    request: vi.fn(async (method: string, path: string, body?: unknown): Promise<unknown> => {
      const answer = answers.get(`${method} ${path}`);
      if (!answer) throw new TypeError("Failed to fetch");
      return answer(body);
    }),
    logout: vi.fn(async () => {}),
  },
  session: { load: vi.fn(async () => worker) },
  outbox: { list: vi.fn(async () => []) },
}));
const worker = vi.hoisted(() => ({ userId: 7, role: "WORKER", name: "Asha", refreshToken: "r1" }));

vi.mock("@/lib/services", () => ({
  useServices: () => services,
  useStoredSession: () => worker,
  ROLE_HOME: { WORKER: "/worker/" },
}));
vi.mock("next/navigation", () => ({ useRouter: () => router }));
vi.mock("next/link", () => ({
  default: ({ href, children, ...rest }: { href: string; children: ReactNode }) => (
    <a href={href} {...rest}>
      {children}
    </a>
  ),
}));

const TEXT = "GET /api/v1/consent/current?lang=hi";
const AGREE = "POST /api/v1/me/consent";
const wording = (version: string, line: string) => () => ({ version, language: "hi", text: `# सहमति\n${line}` });
const agree = () => screen.getByRole("button", { name: hi.consent.agree }) as HTMLButtonElement;
const posts = () => services.api.request.mock.calls.filter(([method]) => method === "POST");

async function open() {
  render(<ConsentPage />, { wrapper: I18nProvider });
  await act(async () => {});
}

const online = (value: boolean) => vi.spyOn(navigator, "onLine", "get").mockReturnValue(value);

beforeEach(() => {
  answers.clear();
  answers.set(TEXT, wording("consent-v2", "नया पाठ"));
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  vi.clearAllMocks();
});

describe("new consent page", () => {
  it("showsTheCurrentTextInTheWorkersLanguage", async () => {
    await open();

    expect(screen.getByText("नया पाठ")).toBeDefined();
    expect(agree().disabled).toBe(false);
    expect(screen.getByRole("link", { name: hi.consent.notNow }).getAttribute("href")).toBe("/worker/");
  });

  it("iAgreeRecordsTheVersionShownAndGoesHome", async () => {
    answers.set(AGREE, () => ({ consentId: 4 }));
    await open();

    await act(async () => {
      fireEvent.click(agree());
    });

    expect(posts()).toEqual([
      ["POST", "/api/v1/me/consent", { version: "consent-v2", language: "hi" }, expect.objectContaining({ asUser: 7 })],
    ]);
    expect(router.push).toHaveBeenCalledWith("/worker/");
  });

  it("notNowChangesNothing", async () => {
    await open();

    fireEvent.click(screen.getByRole("link", { name: hi.consent.notNow }));

    expect(posts()).toEqual([]);
  });

  it("saysSoAndStaysWhenTheAnswerIsNotRecorded", async () => {
    await open();

    await act(async () => {
      fireEvent.click(agree());
    });

    expect(screen.getByRole("alert").textContent).toContain(hi.consent.failed);
    expect(router.push).not.toHaveBeenCalled();
    expect(agree().disabled).toBe(false);
  });

  // The server refused it: not something a better connection would fix.
  it("sendsTheWorkerToTheCoordinatorWhenTheServerRefuses", async () => {
    for (const [status, message] of [
      [409, "consentNeeded"],
      [400, "Consent language must be hi or en"],
    ] as const) {
      answers.set(AGREE, () => {
        throw new ApiError(status, { message });
      });
      await open();

      await act(async () => {
        fireEvent.click(agree());
      });

      expect(screen.getByRole("alert").textContent).toContain(hi.consent.askCoordinator);
      expect(screen.queryByText(hi.consent.failed, { exact: false })).toBeNull();
      cleanup();
    }
  });

  it("doesNotBlameTheConnectionForAServerError", async () => {
    answers.set(AGREE, () => {
      throw new ApiError(500, null);
    });
    await open();

    await act(async () => {
      fireEvent.click(agree());
    });

    expect(screen.getByRole("alert").textContent).toContain(hi.consent.tryAgain);
  });

  // The version moved while the page was open: the new text must be read first.
  it("showsTheNewTextWhenTheVersionShownIsStale", async () => {
    answers.set(AGREE, () => {
      answers.set(TEXT, wording("consent-v3", "और नया पाठ"));
      throw new ApiError(400, { message: "Consent version must be consent-v3" });
    });
    await open();

    await act(async () => {
      fireEvent.click(agree());
    });

    expect(screen.getByText("और नया पाठ")).toBeDefined();
    expect(screen.getByRole("alert").textContent).toContain(hi.consent.changed);
    expect(router.push).not.toHaveBeenCalled();
  });

  it("isOnlineOnly", async () => {
    online(false);
    await open();

    expect(screen.getByText(hi.results.offline)).toBeDefined();
    expect(agree().disabled).toBe(true);

    online(true);
    await act(async () => {
      window.dispatchEvent(new Event("online"));
    });
    expect(screen.queryByText(hi.results.offline)).toBeNull();
    expect(agree().disabled).toBe(false);
  });

  it("offersARetryWhenTheTextCannotBeLoadedAndAllowsNoAgreement", async () => {
    answers.delete(TEXT);
    await open();

    expect(screen.getByRole("alert").textContent).toContain(hi.consent.loadFailed);
    expect(agree().disabled).toBe(true);

    answers.set(TEXT, wording("consent-v2", "नया पाठ"));
    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: hi.admin.retry }));
    });
    expect(screen.getByText("नया पाठ")).toBeDefined();
    expect(agree().disabled).toBe(false);
  });
});
