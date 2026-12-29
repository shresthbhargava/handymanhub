// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import type { OpsReportDto } from "@/lib/api/types";
import ReportPage from "./page";

const report = (days: number, overrides: Partial<OpsReportDto> = {}): OpsReportDto => ({
  days,
  from: "2026-12-22T10:00:00Z",
  to: "2026-12-29T10:00:00Z",
  evidenceSubmitted: 41,
  assessmentsRecorded: 37,
  openAssignments: 12,
  overdueAssignments: 3,
  needsSecondRater: 5,
  staleDrafts: 2,
  practicalTestsRecorded: 6,
  consentWithdrawals: 1,
  biasModel: "none",
  biasModelComputedAt: null,
  turnaround: {
    medianHours: 4,
    assessments: 5,
    perMentor: [
      { mentorProfileId: 1, mentorName: "Ravi", assessments: 2, medianHours: 3.5 },
      { mentorProfileId: 2, mentorName: "Sunita", assessments: 0, medianHours: null },
    ],
  },
  ...overrides,
});

const services = vi.hoisted(() => ({
  api: {
    request: vi.fn(async (_method: string, path: string): Promise<unknown> => {
      const days = Number(new URL(path, "http://x").searchParams.get("days"));
      if (path.startsWith("/api/v1/admin/ops-report?")) return days === 14 ? report14() : report7();
      throw new TypeError("Failed to fetch");
    }),
    download: vi.fn(async () => new Blob(["metric\r\n"])),
  },
}));
const report7 = vi.hoisted(() => vi.fn());
const report14 = vi.hoisted(() => vi.fn());
const admin = vi.hoisted(() => ({ userId: 3, role: "ADMIN", name: "Coordinator", refreshToken: "r1" }));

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

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe("ops report page", () => {
  it("showsTheLastSevenDaysFirst", async () => {
    report7.mockReturnValue(report(7));
    render(<ReportPage />, { wrapper: I18nProvider });

    const figures = await screen.findByRole("list", { name: hi.admin.reportFigures });
    expect(within(figures).getByText(hi.admin.figures.evidenceSubmitted).parentElement?.textContent).toContain("41");
    expect(within(figures).getByText(hi.admin.figures.overdueAssignments).parentElement?.textContent).toContain("3");
    expect(within(figures).getByText(hi.admin.figures.needsSecondRater).parentElement?.textContent).toContain("5");
    expect(screen.getByText(hi.admin.biasModelNone)).toBeDefined();
    expect(services.api.request).toHaveBeenCalledWith("GET", "/api/v1/admin/ops-report?days=7", undefined, {
      asUser: 3,
      timeoutMs: 30_000,
    });
    expect(screen.getByRole("button", { name: hi.admin.reportDays.replace("{days}", "7") }).getAttribute("aria-pressed"))
      .toBe("true");
  });

  it("namesTheCurrentBiasModelRun", async () => {
    report7.mockReturnValue(report(7, { biasModel: "dev-shrink-1 run 12" }));
    render(<ReportPage />, { wrapper: I18nProvider });

    expect(await screen.findByText(hi.admin.biasModel.replace("{model}", "dev-shrink-1 run 12"))).toBeDefined();
    expect(screen.queryByText(hi.admin.biasModelNone)).toBeNull();
  });

  it("saysWhenTheBiasModelWasComputed", async () => {
    report7.mockReturnValue(
      report(7, { biasModel: "dev-shrink-1 run 12", biasModelComputedAt: "2026-12-28T19:30:00Z" }),
    );
    render(<ReportPage />, { wrapper: I18nProvider });

    const when = new Intl.DateTimeFormat("hi-IN", { dateStyle: "medium", timeStyle: "short" }).format(
      new Date("2026-12-28T19:30:00Z"),
    );
    expect(await screen.findByText(hi.admin.biasModelComputedAt.replace("{time}", when))).toBeDefined();
    expect(screen.queryByText(hi.admin.biasModelStale)).toBeNull();
  });

  // The report's "to" is 2026-12-29T10:00Z: a model from 01:00 IST two nights ago is 38.5 hours old.
  it("aModelMoreThan25HoursOldSaysANightWasMissed", async () => {
    report7.mockReturnValue(
      report(7, { biasModel: "dev-shrink-1 run 11", biasModelComputedAt: "2026-12-27T19:30:00Z" }),
    );
    render(<ReportPage />, { wrapper: I18nProvider });

    expect(await screen.findByText(hi.admin.biasModelStale)).toBeDefined();
  });

  it("noModelYetShowsNoComputedTime", async () => {
    report7.mockReturnValue(report(7));
    render(<ReportPage />, { wrapper: I18nProvider });

    await screen.findByText(hi.admin.biasModelNone);
    expect(screen.queryByText(new RegExp(hi.admin.biasModelComputedAt.split("{time}")[0]))).toBeNull();
    expect(screen.queryByText(hi.admin.biasModelStale)).toBeNull();
  });

  it("countsOfAssessmentsArePlural", async () => {
    report7.mockReturnValue(
      report(7, {
        turnaround: {
          medianHours: 2,
          assessments: 5,
          perMentor: [{ mentorProfileId: 1, mentorName: "Ravi", assessments: 1, medianHours: 2 }],
        },
      }),
    );
    render(<ReportPage />, { wrapper: I18nProvider });

    expect(await screen.findByText("माध्यिका 2.0 घंटे, 5 आकलनों पर")).toBeDefined();
    expect(screen.getByText("Ravi: माध्यिका 2.0 घंटे, 1 आकलन पर")).toBeDefined();
  });

  it("aReportThatFailsToLoadCanBeRetried", async () => {
    report7.mockImplementationOnce(() => {
      throw new TypeError("Failed to fetch");
    });
    report7.mockReturnValue(report(7));
    render(<ReportPage />, { wrapper: I18nProvider });

    expect((await screen.findByRole("alert")).textContent).toContain(hi.admin.loadFailed);
    fireEvent.click(screen.getByRole("button", { name: (name) => name.includes(hi.admin.retry) }));

    expect(await screen.findByRole("list", { name: hi.admin.reportFigures })).toBeDefined();
    expect(services.api.request).toHaveBeenCalledTimes(2);
  });

  it("aFailedCsvDownloadSaysWhy", async () => {
    report7.mockReturnValue(report(7));
    services.api.download.mockRejectedValueOnce(new TypeError("Failed to fetch"));
    render(<ReportPage />, { wrapper: I18nProvider });
    await screen.findByRole("list", { name: hi.admin.reportFigures });

    fireEvent.click(screen.getByRole("button", { name: (name) => name.includes(hi.admin.downloadReport) }));

    expect((await screen.findByRole("alert")).textContent).toContain(hi.admin.problems.network);
  });

  it("aMedianOfNoneIsSaidNotShownAsZero", async () => {
    report7.mockReturnValue(report(7, { turnaround: { medianHours: null, assessments: 0, perMentor: [] } }));
    render(<ReportPage />, { wrapper: I18nProvider });

    expect(await screen.findByText(hi.admin.turnaroundNone)).toBeDefined();
    expect(screen.queryByText(/0\.0/)).toBeNull();
  });

  it("perMentorRowsShowTheMedianOrThatThereWasNone", async () => {
    report7.mockReturnValue(report(7));
    render(<ReportPage />, { wrapper: I18nProvider });

    const rows = await screen.findByRole("list", { name: hi.admin.turnaroundPerMentor });
    const items = within(rows).getAllByRole("listitem");
    expect(items[0].textContent).toContain("Ravi");
    expect(items[0].textContent).toContain("3.5");
    expect(items[1].textContent).toContain("Sunita");
    expect(items[1].textContent).toContain(hi.admin.turnaroundMentorNone.replace("{name}", "Sunita"));
  });

  it("choosingFourteenDaysLoadsThatReport", async () => {
    report7.mockReturnValue(report(7));
    report14.mockReturnValue(report(14, { evidenceSubmitted: 99 }));
    render(<ReportPage />, { wrapper: I18nProvider });
    await screen.findByRole("list", { name: hi.admin.reportFigures });

    fireEvent.click(screen.getByRole("button", { name: hi.admin.reportDays.replace("{days}", "14") }));

    const figures = await screen.findByRole("list", { name: hi.admin.reportFigures });
    await within(figures).findByText("99");
    expect(services.api.request).toHaveBeenCalledWith("GET", "/api/v1/admin/ops-report?days=14", undefined, {
      asUser: 3,
      timeoutMs: 30_000,
    });
  });

  it("downloadsTheCsvForTheChosenDays", async () => {
    report7.mockReturnValue(report(7));
    URL.createObjectURL = vi.fn(() => "blob:x");
    URL.revokeObjectURL = vi.fn();
    render(<ReportPage />, { wrapper: I18nProvider });
    await screen.findByRole("list", { name: hi.admin.reportFigures });

    fireEvent.click(screen.getByRole("button", { name: (name) => name.includes(hi.admin.downloadReport) }));

    await screen.findByText(/hunarsetu-ops-report-7d-\d{4}-\d{2}-\d{2}\.csv/);
    expect(services.api.download).toHaveBeenCalledWith("/api/v1/admin/ops-report.csv?days=7", {
      asUser: 3,
      timeoutMs: 120_000,
    });
  });
});
