// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import type { CollusionReportRow } from "@/lib/api/types";
import { RUNBOOK_COLLUSION } from "@/lib/adminData";
import AdminPage from "./page";

const collusion = vi.hoisted(() => vi.fn());
const services = vi.hoisted(() => ({
  api: {
    request: vi.fn(async (_method: string, path: string): Promise<unknown> => {
      if (path === "/api/v1/admin/assessment-backlog") return { open: [], singleRater: [], unassigned: [] };
      if (path === "/api/v1/admin/mentors") return [];
      if (path === "/api/v1/admin/collusion-report") return collusion();
      throw new TypeError("Failed to fetch");
    }),
  },
}));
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

const row = (overrides: Partial<CollusionReportRow> = {}): CollusionReportRow => ({
  mentorProfileId: 4,
  mentorName: "Ravi",
  workerProfileId: 9,
  workerName: "Sita",
  items: 5,
  meanExcess: 2,
  ...overrides,
});

async function section() {
  return screen.findByRole("region", { name: hi.admin.collusionTitle });
}

/** The collapsed list: its summary shows only the title and the count. */
async function details() {
  const region = await section();
  const summary = await within(region).findByText(
    (_, element) => element?.tagName === "SUMMARY" && element.textContent?.startsWith(hi.admin.collusionTitle) === true,
  );
  return { region, summary, details: summary.closest("details")! };
}

/** Opens the list, as a tap on its summary does. */
async function expanded() {
  const found = await details();
  fireEvent.click(found.summary);
  expect(found.details.open).toBe(true);
  return found.region;
}

describe("admin home: ratings to look at", () => {
  it("listsEachFlaggedPairWithBothNamesInTheServersOrder", async () => {
    collusion.mockReturnValue([row(), row({ mentorName: "Asha", workerName: "Mohan", items: 7, meanExcess: 1.0667 })]);
    render(<AdminPage />, { wrapper: I18nProvider });

    const items = within(await expanded()).getAllByRole("listitem");
    expect(items).toHaveLength(2);
    expect(items[0].textContent).toContain(hi.admin.collusionPair.replace("{mentor}", "Ravi").replace("{worker}", "Sita"));
    expect(items[0].textContent).toContain(
      hi.admin.collusionDetail.replace("{items}", "5").replace("{excess}", "2.0000"),
    );
    expect(items[1].textContent).toContain(
      hi.admin.collusionPair.replace("{mentor}", "Asha").replace("{worker}", "Mohan"),
    );
    expect(items[1].textContent).toContain(
      hi.admin.collusionDetail.replace("{items}", "7").replace("{excess}", "1.0667"),
    );
    expect(services.api.request).toHaveBeenCalledWith("GET", "/api/v1/admin/collusion-report", undefined, {
      asUser: 3,
      timeoutMs: 30_000,
    });
  });

  it("namesAreHiddenUntilTheListIsOpenedAndTheCountShows", async () => {
    collusion.mockReturnValue([row(), row({ mentorProfileId: 5, mentorName: "Asha", workerName: "Mohan" })]);
    render(<AdminPage />, { wrapper: I18nProvider });

    const { summary, details: list } = await details();
    expect(list.open).toBe(false);
    expect(summary.textContent).toBe(hi.admin.collusionSummary.replace("{count}", "2"));
    expect(summary.textContent).not.toContain("Ravi");
    // Everything that names someone is inside the closed list, not in its summary.
    for (const name of ["Ravi", "Sita", "Asha", "Mohan"]) {
      const shown = screen.getAllByText((_, element) => element?.tagName === "P" && element.textContent?.includes(name) === true);
      for (const element of shown) {
        expect(list.contains(element)).toBe(true);
        expect(summary.contains(element)).toBe(false);
      }
    }

    fireEvent.click(summary);
    expect(list.open).toBe(true);
  });

  // The server's 4 places: a pair just over the line never reads as 1.00.
  it("showsTheExcessToFourPlacesSoAFlagNeverReadsAsOne", async () => {
    collusion.mockReturnValue([row({ meanExcess: 1.0033 })]);
    render(<AdminPage />, { wrapper: I18nProvider });

    const item = within(await expanded()).getAllByRole("listitem")[0];
    expect(item.textContent).toContain(hi.admin.collusionDetail.replace("{items}", "5").replace("{excess}", "1.0033"));
    expect(item.textContent).not.toContain("1.00 ");
  });

  it("saysWhenNothingIsFlagged", async () => {
    collusion.mockReturnValue([]);
    render(<AdminPage />, { wrapper: I18nProvider });

    expect((await details()).summary.textContent).toBe(hi.admin.collusionSummary.replace("{count}", "0"));
    const region = await expanded();
    expect(await within(region).findByText(hi.admin.collusionNone)).toBeDefined();
    expect(within(region).queryByRole("listitem")).toBeNull();
  });

  it("explainsThatAFlagIsAPromptToLookAndLinksTheRunbook", async () => {
    collusion.mockReturnValue([row()]);
    render(<AdminPage />, { wrapper: I18nProvider });

    const region = await expanded();
    expect(within(region).getByText(hi.admin.collusionHelp)).toBeDefined();
    const link = within(region).getByRole("link", { name: (name) => name.includes(hi.admin.collusionRunbook) });
    expect(link.getAttribute("href")).toBe(RUNBOOK_COLLUSION);
  });

  it("aNameThatIsGoneIsShownByItsId", async () => {
    collusion.mockReturnValue([row({ mentorName: null, workerName: null })]);
    render(<AdminPage />, { wrapper: I18nProvider });

    const item = (await within(await expanded()).findAllByRole("listitem"))[0];
    expect(item.textContent).toContain(hi.admin.collusionPair.replace("{mentor}", "4").replace("{worker}", "9"));
  });

  it("aReportThatFailsToLoadCanBeRetriedWithoutHidingTheBacklog", async () => {
    collusion.mockImplementationOnce(() => {
      throw new TypeError("Failed to fetch");
    });
    collusion.mockReturnValue([]);
    render(<AdminPage />, { wrapper: I18nProvider });

    const region = await section();
    expect((await within(region).findByRole("alert")).textContent).toContain(hi.admin.loadFailed);
    expect(await screen.findByRole("heading", { name: hi.admin.openSection })).toBeDefined();
    fireEvent.click(within(region).getByRole("button", { name: (name) => name.includes(hi.admin.retry) }));

    fireEvent.click((await details()).summary);
    expect(await within(region).findByText(hi.admin.collusionNone)).toBeDefined();
  });
});
