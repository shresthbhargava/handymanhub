import type { ApiClient } from "./api/client";
import type { TaskResponse, TradeResponse } from "./api/types";
import { openDb } from "./db";

export type CatalogueTask = TaskResponse & { tradeId: number };
export type TaskCatalogue = { trades: TradeResponse[]; tasks: CatalogueTask[] };

const KEY = "tasks";
/** How long a saved list waits for a fresh one before it is used. */
const PATIENCE_MS = 4_000;

async function fetchCatalogue(api: ApiClient): Promise<TaskCatalogue> {
  const get = <T>(path: string) => api.request<T>("GET", path, undefined, { auth: false });
  const trades = await get<TradeResponse[]>("/api/v1/trades");
  const perTrade = await Promise.all(
    trades.map(async ({ id, code }) => {
      const tasks = await get<TaskResponse[]>(`/api/v1/trades/${encodeURIComponent(code)}/tasks`);
      return tasks.map((task) => ({ ...task, tradeId: id }));
    }),
  );
  return { trades, tasks: perTrade.flat() };
}

/**
 * Every trade's tasks: fresh from the server and saved on the phone, or the
 * saved list when there is no (or too slow a) network. null if there is neither.
 */
export async function loadTaskCatalogue(api: ApiClient): Promise<TaskCatalogue | null> {
  const saved: TaskCatalogue | null = await openDb()
    .then((db) => db.get("session", KEY))
    .then((value) => value ?? null)
    .catch(() => null);

  const fresh = fetchCatalogue(api).then(async (catalogue) => {
    // Failing to save it is no reason not to use it.
    await openDb()
      .then((db) => db.put("session", catalogue, KEY))
      .catch((e) => console.warn("Could not save the task list", e));
    return catalogue;
  });
  const freshOrSaved = fresh.catch(() => saved);
  if (!saved) return freshOrSaved;

  let timer: ReturnType<typeof setTimeout> | undefined;
  const patience = new Promise<TaskCatalogue>((resolve) => {
    timer = setTimeout(() => resolve(saved), PATIENCE_MS);
  });
  return Promise.race([freshOrSaved, patience]).finally(() => clearTimeout(timer));
}
