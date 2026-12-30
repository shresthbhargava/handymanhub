// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import { ApiError } from "@/lib/api/errors";
import type { PracticalTestListDto, TaskResponse, TradeResponse } from "@/lib/api/types";
import TestListsPage from "./page";

const trade: TradeResponse = { id: 7, code: "ELEC", nameEn: "Electrician", nameHi: "बिजली मिस्त्री" };
const task = (id: number, safetyCritical = false): TaskResponse => ({
  id,
  code: `ELEC_${id}`,
  nameEn: `Task ${id}`,
  nameHi: `काम ${id}`,
  difficulty: 2,
  safetyCritical,
  nosCode: null,
  rubricJson: null,
});
const listed = (t: TaskResponse) => ({
  taskId: t.id,
  code: t.code,
  nameEn: t.nameEn,
  nameHi: t.nameHi,
  difficulty: t.difficulty,
  safetyCritical: t.safetyCritical,
});
const list = (overrides: Partial<PracticalTestListDto>): PracticalTestListDto => ({
  id: 1,
  tradeId: 7,
  tradeCode: "ELEC",
  version: 1,
  createdAt: "2026-12-30T04:00:00Z",
  createdBy: 3,
  frozenAt: "2026-12-30T05:00:00Z",
  frozenBy: 3,
  current: true,
  testCount: 0,
  taskCodesSha256: "c0ffee",
  missingSafetyCritical: [],
  tasks: [listed(task(11))],
  ...overrides,
});

const server = vi.hoisted(() => ({
  lists: [] as unknown[],
  posted: [] as [string, unknown][],
  refuseFreeze: null as null | (() => never),
}));
const services = vi.hoisted(() => ({
  api: {
    request: vi.fn(async (method: string, path: string, body?: unknown): Promise<unknown> => {
      if (method === "GET" && path === "/api/v1/trades") return [trade];
      if (method === "GET" && path === "/api/v1/trades/ELEC/tasks") return [task(11), task(12, true)];
      if (method === "GET" && path === "/api/v1/pilot/practical-test-lists?tradeId=7") return server.lists;
      if (method === "POST" && path.endsWith("/freeze")) {
        server.posted.push([path, body]);
        if (server.refuseFreeze) server.refuseFreeze();
        return { ...(server.lists[0] as object), frozenAt: "2026-12-30T06:00:00Z", frozenBy: 3, current: true };
      }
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
  server.posted = [];
  server.refuseFreeze = null;
});

const l = hi.admin.lists;
const fill = (text: string, values: Record<string, string | number>) =>
  text.replace(/\{(\w+)\}/g, (_, key: string) => String(values[key]));

async function openTrade() {
  render(<TestListsPage />, { wrapper: I18nProvider });
  fireEvent.change(await screen.findByLabelText(hi.admin.trade), { target: { value: "7" } });
}

describe("practical-test lists screen", () => {
  it("freezingOverTestsAsksForTheBoxAndAReasonFirst", async () => {
    server.lists = [
      list({ id: 2, version: 2, frozenAt: null, frozenBy: null, current: false, tasks: [listed(task(11))], missingSafetyCritical: ["ELEC_12"] }),
      list({ id: 1, version: 1, testCount: 4 }),
    ];
    await openTrade();

    expect(await screen.findByText(fill(l.cohortWarning, { count: 4, version: 1 }), { exact: false })).toBeTruthy();
    expect(screen.getByText(fill(l.missingSafety, { codes: "ELEC_12" }), { exact: false })).toBeTruthy();
    const freeze = screen.getByRole("button", { name: fill(l.freeze, { version: 2 }) });

    fireEvent.click(freeze);
    expect(await screen.findByText(l.problems.confirm, { exact: false })).toBeTruthy();
    expect(screen.getByText(l.problems.reason, { exact: false })).toBeTruthy();
    expect(server.posted).toEqual([]);

    fireEvent.click(screen.getByLabelText(l.confirm));
    fireEvent.change(screen.getByLabelText(l.reason), { target: { value: "  Adds the earthing task  " } });
    fireEvent.click(freeze);

    expect(await screen.findByText(fill(l.frozen, { version: 2 }), { exact: false })).toBeTruthy();
    expect(server.posted).toEqual([
      ["/api/v1/admin/practical-test-lists/2/freeze", { confirm: true, reason: "Adds the earthing task" }],
    ]);
  });

  it("freezingWithNoTestsUnderTheCurrentListAsksNothing", async () => {
    server.lists = [list({ id: 2, version: 2, frozenAt: null, frozenBy: null, current: false }), list({ id: 1 })];
    await openTrade();

    fireEvent.click(await screen.findByRole("button", { name: fill(l.freeze, { version: 2 }) }));
    expect(await screen.findByText(fill(l.frozen, { version: 2 }), { exact: false })).toBeTruthy();
    expect(screen.queryByLabelText(l.confirm)).toBeNull();
    expect(server.posted).toEqual([["/api/v1/admin/practical-test-lists/2/freeze", {}]]);
  });

  it("unsavedTasksMustBeSavedBeforeFreezing", async () => {
    server.lists = [list({ id: 2, version: 1, frozenAt: null, frozenBy: null, current: false })];
    await openTrade();

    expect(await screen.findByText(l.noCurrent)).toBeTruthy();
    // Ticks the second task: the draft has only the first saved.
    fireEvent.click(screen.getByRole("checkbox", { name: /ELEC_12/ }));
    expect(screen.getByText(l.unsaved)).toBeTruthy();
    expect((screen.getByRole("button", { name: fill(l.freeze, { version: 1 }) }) as HTMLButtonElement).disabled).toBe(true);
  });

  // A test recorded since the lists were loaded: the screen knows of none under version 1.
  it("asksForTheBoxAndAReasonAfterTheServerSaysTheyAreNeeded", async () => {
    const draft = list({ id: 2, version: 2, frozenAt: null, frozenBy: null, current: false });
    server.lists = [draft, list({ id: 1, version: 1, testCount: 0 })];
    server.refuseFreeze = () => {
      server.lists = [draft, list({ id: 1, version: 1, testCount: 1 })];
      throw new ApiError(409, {
        message: "1 practical tests are recorded under version 1: freezing version 2 ends that cohort. "
          + "Send confirm=true and a reason",
      });
    };
    await openTrade();
    expect(screen.queryByLabelText(l.confirm)).toBeNull();

    fireEvent.click(await screen.findByRole("button", { name: fill(l.freeze, { version: 2 }) }));

    expect(await screen.findByLabelText(l.confirm)).toBeTruthy();
    expect(screen.getByLabelText(l.reason)).toBeTruthy();
    expect(screen.getByText(fill(l.cohortWarning, { count: 1, version: 1 }), { exact: false })).toBeTruthy();
  });

  // A test held under the current version can't be entered once the next is frozen.
  it("tellsTheAdminToEnterHeldTestsBeforeFreezingTheNextVersion", async () => {
    for (const testCount of [4, 0]) {
      server.lists = [
        list({ id: 2, version: 2, frozenAt: null, frozenBy: null, current: false }),
        list({ id: 1, version: 1, testCount }),
      ];
      await openTrade();

      const rule = await screen.findByText(fill(l.enterFirst, { version: 1, next: 2 }), { exact: false });
      expect(rule, `tests: ${testCount}`).toBeTruthy();
      cleanup();
    }
  });

  it("saysNothingOfHeldTestsForAFirstVersion", async () => {
    server.lists = [list({ id: 2, version: 1, frozenAt: null, frozenBy: null, current: false })];
    await openTrade();

    await screen.findByRole("button", { name: fill(l.freeze, { version: 1 }) });
    expect(screen.queryByText(fill(l.enterFirst, { version: 0, next: 1 }), { exact: false })).toBeNull();
    expect(screen.queryByText(/version 0|वर्शन 0/)).toBeNull();
  });
});

