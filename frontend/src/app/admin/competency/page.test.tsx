// @vitest-environment jsdom
import { cleanup, render, screen, within } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import type { SkillCardDto } from "@/lib/api/types";
import CompetencyPage from "./page";

const card = (biasModel: NonNullable<SkillCardDto["biasModel"]>): SkillCardDto => ({
  formulaVersion: "vci-2",
  biasModel,
  experimental: true,
  trades: [
    {
      tradeCode: "ELEC",
      nameEn: "Electrician",
      nameHi: "बिजली मिस्त्री",
      level: "LEVEL_3",
      tradeScore: 0.734,
      safetyCapped: false,
      evidenceCount: 2,
      tasks: [
        {
          code: "SWITCHBOARD",
          nameEn: "Switchboard wiring",
          nameHi: "स्विचबोर्ड वायरिंग",
          score: 0.7337681818,
          nEff: 3,
          levelShown: true,
          terms: [
            { evidenceId: "e1", ageDays: 0, recency: 1, confidence: 1, weight: 3, rating: 0.85715, rawRating: 1 },
            { evidenceId: "e2", ageDays: 0, recency: 1, confidence: 1, weight: 3, rating: 0.75, rawRating: 0.75 },
          ],
        },
      ],
    },
  ],
});

const services = vi.hoisted(() => ({
  api: {
    request: vi.fn(async (_method: string, path: string): Promise<unknown> => {
      if (path === "/api/v1/workers/7/competency") return explanation();
      if (path === "/api/v1/pilot/workers") return [];
      throw new TypeError("Failed to fetch");
    }),
  },
}));
const explanation = vi.hoisted(() => vi.fn());
const admin = vi.hoisted(() => ({ userId: 3, role: "ADMIN", name: "Coordinator", refreshToken: "r1" }));

vi.mock("@/lib/services", () => ({
  useServices: () => services,
  useStoredSession: () => admin,
  ROLE_HOME: { ADMIN: "/admin/" },
}));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }),
  useSearchParams: () => new URLSearchParams("workerId=7"),
}));
vi.mock("next/link", () => ({
  default: ({ href, children, ...rest }: { href: string; children: ReactNode }) => (
    <a href={href} {...rest}>
      {children}
    </a>
  ),
}));

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe("competency page", () => {
  it("showsTheCorrectedRatingWithTheRawOneInBracketsWhenTheyDiffer", async () => {
    explanation.mockReturnValue(card({ version: "dev-shrink-1", runId: 12 }));
    render(<CompetencyPage />, { wrapper: I18nProvider });

    const table = await screen.findByRole("table");
    const rows = within(table).getAllByRole("row");
    expect(within(rows[1]).getByText("0.857 (1.000)")).toBeDefined();
    expect(within(rows[2]).getByText("0.750")).toBeDefined();
    expect(within(rows[2]).queryByText(/\(/)).toBeNull();
    expect(screen.getByText(hi.admin.rawInBrackets)).toBeDefined();
  });

  it("namesTheModelRun", async () => {
    explanation.mockReturnValue(card({ version: "dev-shrink-1", runId: 12 }));
    render(<CompetencyPage />, { wrapper: I18nProvider });

    expect(
      await screen.findByText(
        hi.admin.biasModelRun.replace("{version}", "dev-shrink-1").replace("{runId}", "12"),
      ),
    ).toBeDefined();
  });

  it("saysWhenThereIsNoModelYet", async () => {
    explanation.mockReturnValue(card({ version: "none", runId: null }));
    render(<CompetencyPage />, { wrapper: I18nProvider });

    expect(await screen.findByText(hi.admin.biasModelNone)).toBeDefined();
    // Nothing is corrected yet, so there is nothing to explain about brackets.
    expect(screen.queryByText(hi.admin.rawInBrackets)).toBeNull();
  });

  it("keepsTheExperimentalLabel", async () => {
    explanation.mockReturnValue(card({ version: "dev-shrink-1", runId: 12 }));
    render(<CompetencyPage />, { wrapper: I18nProvider });

    await screen.findByRole("table");
    // Once at the top of the page and once next to the task's score.
    expect(screen.getAllByText(hi.score.experimental)).toHaveLength(2);
  });
});
