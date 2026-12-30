// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import { ApiError } from "@/lib/api/errors";
import type { PracticalTestListDto } from "@/lib/api/types";
import type { TaskCatalogue } from "@/lib/tasks";
import AssessorPage from "./page";

const catalogue: TaskCatalogue = {
  trades: [{ id: 7, code: "ELEC", nameEn: "Electrician", nameHi: "बिजली मिस्त्री" }],
  tasks: [11, 12].map((id) => ({
    id,
    tradeId: 7,
    code: `ELEC_${id}`,
    nameEn: `Task ${id}`,
    nameHi: `काम ${id}`,
    difficulty: 2,
    safetyCritical: false,
    nosCode: null,
    rubricJson: null,
  })),
};
const current: PracticalTestListDto = {
  id: 5,
  tradeId: 7,
  tradeCode: "ELEC",
  version: 2,
  createdAt: "2026-12-01T04:00:00Z",
  createdBy: 3,
  frozenAt: "2026-12-01T05:00:00Z",
  frozenBy: 3,
  current: true,
  testCount: 0,
  taskCodesSha256: "c0ffee",
  missingSafetyCritical: [],
  tasks: [{ taskId: 11, code: "ELEC_11", nameEn: "Task 11", nameHi: "काम 11", difficulty: 2, safetyCritical: false }],
};

const server = vi.hoisted(() => ({
  lists: [] as unknown[],
  post: vi.fn(async (): Promise<unknown> => ({})),
}));
const services = vi.hoisted(() => ({
  api: {
    request: vi.fn(async (method: string, path: string, body?: unknown): Promise<unknown> => {
      if (method === "GET" && path === "/api/v1/pilot/workers") {
        return [{ workerProfileId: 9, userId: 19, workerListingId: 29, name: "Sita", district: "Bhopal", supervisingMentorProfileId: null }];
      }
      if (method === "GET" && path === "/api/v1/pilot/practical-test-lists/current") return server.lists;
      if (method === "GET" && path.startsWith("/api/v1/pilot/practical-tests?")) return [];
      if (method === "POST" && path === "/api/v1/pilot/practical-tests") return (server.post as (b: unknown) => unknown)(body);
      throw new TypeError("Failed to fetch");
    }),
  },
}));
const assessor = vi.hoisted(() => ({ userId: 4, role: "ASSESSOR", name: "Asha", refreshToken: "r1" }));

vi.mock("@/lib/services", () => ({
  useServices: () => services,
  useStoredSession: () => assessor,
  ROLE_HOME: { ASSESSOR: "/assessor/" },
}));
vi.mock("@/lib/tasks", () => ({ loadTaskCatalogue: async () => catalogue }));
vi.mock("@/components/AppHeader", () => ({ AppHeader: () => null }));
vi.mock("next/navigation", () => ({ useRouter: () => ({ replace: vi.fn(), push: vi.fn(), prefetch: vi.fn() }) }));

beforeEach(() => {
  server.lists = [current];
  server.post.mockImplementation(async () => ({}));
});
afterEach(() => {
  cleanup();
  vi.useRealTimers();
  vi.clearAllMocks();
});

const t = hi.assessor;
const listGets = () =>
  services.api.request.mock.calls.filter(([method, path]) => method === "GET" && path.endsWith("/practical-test-lists/current"));

async function fillForm() {
  render(<AssessorPage />, { wrapper: I18nProvider });
  fireEvent.change(await screen.findByLabelText(t.worker), { target: { value: "9" } });
  fireEvent.change(screen.getByLabelText(t.task), { target: { value: "11" } });
  fireEvent.change(screen.getByLabelText(t.score), { target: { value: "70" } });
}

describe("assessor page and the practical-test list", () => {
  it("offersOnlyTheCurrentListsTasksAndSendsItsId", async () => {
    await fillForm();
    const options = [...(screen.getByLabelText(t.task) as HTMLSelectElement).options].map((o) => o.value);
    // Task 12 is in the catalogue but not on the list.
    expect(options).toEqual(["", "11"]);

    fireEvent.click(screen.getByRole("button", { name: t.submit }));
    await waitFor(() => expect(server.post).toHaveBeenCalledTimes(1));
    expect(server.post).toHaveBeenCalledWith(expect.objectContaining({ workerProfileId: 9, taskId: 11, listId: 5, score: 70 }));
  });

  it("saysSoWhenNoListIsFrozen", async () => {
    server.lists = [];
    render(<AssessorPage />, { wrapper: I18nProvider });
    expect(await screen.findByText(t.noList)).toBeTruthy();
    expect(screen.queryByLabelText(t.task)).toBeNull();
  });

  it("reloadsTheListsWhenTheServerSaysTheyChanged", async () => {
    server.post.mockImplementation(async () => {
      throw new ApiError(409, { message: "Practical test list changed (version 3 is current): reload" });
    });
    await fillForm();
    expect(listGets()).toHaveLength(1);

    fireEvent.click(screen.getByRole("button", { name: t.submit }));
    expect(await screen.findByText(t.problems.listChanged, { exact: false })).toBeTruthy();
    await waitFor(() => expect(listGets()).toHaveLength(2));
  });

  it("followsTheClockAgainAfterASaveWithATimeTheAssessorSet", async () => {
    vi.useFakeTimers({ toFake: ["Date"], now: new Date(2027, 0, 15, 10, 30, 20) });
    await fillForm();
    const when = () => screen.getByLabelText(t.conductedAt) as HTMLInputElement;
    fireEvent.change(when(), { target: { value: "2027-01-15T09:00" } });
    // The server takes five minutes to answer.
    server.post.mockImplementationOnce(async () => {
      vi.setSystemTime(new Date(2027, 0, 15, 10, 35, 20));
      return {};
    });

    fireEvent.click(screen.getByRole("button", { name: t.submit }));
    await waitFor(() => expect(when().value).toBe("2027-01-15T10:35"));
    expect(server.post).toHaveBeenLastCalledWith(
      expect.objectContaining({ conductedAt: new Date(2027, 0, 15, 9, 0).toISOString() }),
    );

    // No longer marked as set: the next save takes the time it is sent at.
    vi.setSystemTime(new Date(2027, 0, 15, 11, 45, 40));
    fireEvent.change(screen.getByLabelText(t.score), { target: { value: "60" } });
    fireEvent.click(screen.getByRole("button", { name: t.submit }));
    await waitFor(() => expect(server.post).toHaveBeenCalledTimes(2));
    expect(server.post).toHaveBeenLastCalledWith(
      expect.objectContaining({ conductedAt: new Date(2027, 0, 15, 11, 45).toISOString() }),
    );
    await waitFor(() => expect(when().value).toBe("2027-01-15T11:45"));
  });
});

