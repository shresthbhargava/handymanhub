// @vitest-environment jsdom
import { act, cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import { ApiError } from "@/lib/api/errors";
import WorkersPage from "./page";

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
  session: { load: vi.fn(async () => admin) },
  outbox: { list: vi.fn(async () => []) },
}));
const admin = vi.hoisted(() => ({ userId: 1, role: "ADMIN", name: "Coordinator", refreshToken: "r1" }));

vi.mock("@/lib/services", () => ({
  useServices: () => services,
  useStoredSession: () => admin,
  ROLE_HOME: { ADMIN: "/admin/" },
}));
vi.mock("next/navigation", () => ({ useRouter: () => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }) }));
vi.mock("next/link", () => ({
  default: ({ href, children, ...rest }: { href: string; children: ReactNode }) => (
    <a href={href} {...rest}>
      {children}
    </a>
  ),
}));

const RECORD = "POST /api/v1/admin/workers/11/consent";
const worker = (id: number, name: string, activeVersion?: string) => ({
  workerProfileId: id,
  userId: id + 100,
  workerListingId: id + 200,
  name,
  district: "Bhopal",
  supervisingMentorProfileId: null,
  ...(activeVersion && { activeVersion }),
});
const row = (name: string) => within(screen.getByText(name).closest("li") as HTMLElement);
const recordButton = (name: string) => row(name).queryByRole("button", { name: hi.admin.recordConsent });
const save = () => screen.getByRole("button", { name: hi.admin.save }) as HTMLButtonElement;
const posts = () => services.api.request.mock.calls.filter(([method]) => method === "POST");

async function open() {
  render(<WorkersPage />, { wrapper: I18nProvider });
  await screen.findByText("Behind Worker");
  await act(async () => {});
}

async function openForm() {
  await open();
  await act(async () => {
    fireEvent.click(recordButton("Behind Worker")!);
  });
}

beforeEach(() => {
  answers.clear();
  answers.set("GET /api/v1/pilot/workers", () => [
    worker(11, "Behind Worker", "consent-v1"),
    worker(12, "Current Worker", "consent-v2"),
    worker(13, "Unconsented Worker"),
  ]);
  answers.set("GET /api/v1/admin/mentors", () => [
    { mentorProfileId: 5, userId: 50, name: "Meena Mentor", tradeId: 1 },
  ]);
  answers.set("GET /api/v1/trades", () => []);
  for (const language of ["hi", "en"]) {
    answers.set(`GET /api/v1/consent/current?lang=${language}`, () => ({
      version: "consent-v2",
      language,
      text: `wording in ${language}`,
    }));
  }
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe("admin: record new consent", () => {
  it("isOfferedOnlyForAWorkerWhoseConsentIsBehind", async () => {
    await open();

    expect(recordButton("Behind Worker")).not.toBeNull();
    expect(recordButton("Current Worker")).toBeNull();
    expect(recordButton("Unconsented Worker")).toBeNull();
  });

  it("saysSoAndOffersARetryWhenTheCurrentVersionCannotBeLoaded", async () => {
    const current = answers.get("GET /api/v1/consent/current?lang=hi")!;
    answers.delete("GET /api/v1/consent/current?lang=hi");
    await open();

    // The list itself still works; only who is behind is unknown.
    expect(recordButton("Behind Worker")).toBeNull();
    expect(screen.getByRole("alert").textContent).toContain(hi.admin.consentFailed);

    answers.set("GET /api/v1/consent/current?lang=hi", current);
    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: hi.admin.retry }));
    });
    expect(recordButton("Behind Worker")).not.toBeNull();
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("recordsAWitnessedConsentInTheChosenLanguage", async () => {
    answers.set(RECORD, () => ({ consentId: 9 }));
    await openForm();

    fireEvent.change(screen.getByLabelText(hi.admin.witness), { target: { value: "50" } });
    await act(async () => {
      fireEvent.change(screen.getByLabelText(hi.admin.language), { target: { value: "en" } });
    });
    expect(screen.getByText("wording in en")).toBeDefined();
    // Nothing is recorded until the text has been read out and agreed to.
    expect(save().disabled).toBe(true);
    fireEvent.click(screen.getByRole("checkbox", { name: hi.admin.agreed }));
    await act(async () => {
      fireEvent.click(save());
    });

    expect(posts()).toEqual([
      [
        "POST",
        "/api/v1/admin/workers/11/consent",
        { version: "consent-v2", language: "en", method: "WITNESSED", witnessUserId: 50 },
        expect.objectContaining({ asUser: 1 }),
      ],
    ]);
    expect(screen.getByRole("status").textContent).toContain("Behind Worker की नई सहमति");
    expect(recordButton("Behind Worker")).toBeNull();
  });

  it("theAdminIsTheWitnessUnlessAnotherIsChosenAndAFailureKeepsTheForm", async () => {
    answers.set(RECORD, () => {
      throw new ApiError(409, { message: "consentNeeded" });
    });
    await openForm();
    fireEvent.click(screen.getByRole("checkbox", { name: hi.admin.agreed }));

    await act(async () => {
      fireEvent.click(save());
    });

    expect(posts()[0][2]).toMatchObject({ language: "hi", witnessUserId: 1 });
    expect(screen.getByRole("alert").textContent).toContain(hi.admin.problems.conflict);
    expect(save()).toBeDefined();
  });
});

// Workers never type their rate: the admin sets it here, ₹100 to ₹20,000 or none.
describe("admin: daily rate", () => {
  const RATE = "PUT /api/v1/workers/211/daily-rate";

  async function openRate() {
    answers.set("GET /api/v1/workers/211", () => ({ id: 211, name: "Behind Worker", dailyRate: 650 }));
    await open();
    await act(async () => {
      fireEvent.click(row("Behind Worker").getByRole("button", { name: hi.admin.setRate }));
    });
  }
  const rateBox = () => screen.getByLabelText(hi.admin.dailyRate, { exact: true }) as HTMLInputElement;
  const puts = () => services.api.request.mock.calls.filter(([method]) => method === "PUT");

  it("showsTheCurrentRateAndSavesANewOne", async () => {
    answers.set(RATE, () => ({ id: 211, dailyRate: 900 }));
    await openRate();

    expect(screen.getByText(hi.admin.rateNow.replace("{rate}", "₹650"))).toBeDefined();
    expect(rateBox().value).toBe("650");
    fireEvent.change(rateBox(), { target: { value: "900" } });
    await act(async () => {
      fireEvent.click(save());
    });

    expect(puts().map(([, path, body]) => [path, body])).toEqual([["/api/v1/workers/211/daily-rate", { dailyRate: 900 }]]);
    expect(screen.getByText(hi.admin.rateSaved.replace("{name}", "Behind Worker"))).toBeDefined();
  });

  it("refusesARateOutOfRangeAndClearsOneLeftEmpty", async () => {
    answers.set(RATE, () => ({ id: 211, dailyRate: null }));
    await openRate();

    for (const refused of ["99", "20001", "abc", "500.123"]) {
      fireEvent.change(rateBox(), { target: { value: refused } });
      fireEvent.click(save());
      expect(screen.getByText(hi.admin.problems.dailyRate)).toBeDefined();
    }
    expect(puts()).toEqual([]);

    fireEvent.change(rateBox(), { target: { value: "" } });
    await act(async () => {
      fireEvent.click(save());
    });
    expect(puts().map(([, , body]) => body)).toEqual([{ dailyRate: null }]);
  });
});
