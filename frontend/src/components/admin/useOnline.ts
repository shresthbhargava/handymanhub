import { useCallback, useEffect, useState } from "react";
import { useServices } from "@/lib/services";

/**
 * A GET for the admin's screens. Online only, and nothing is kept on the device:
 * these lists hold other people's personal data.
 * data is undefined while loading, and null when it couldn't be loaded.
 * Each answer is kept with its path, so a new path never shows the last one's.
 */
export function useOnline<T>(userId: number, path: string) {
  const { api } = useServices();
  const [loaded, setLoaded] = useState<{ path: string; data: T | null }>();
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let current = true;
    api.request<T>("GET", path, undefined, { asUser: userId, timeoutMs: 30_000 }).then(
      (data) => current && setLoaded({ path, data }),
      (e) => {
        console.warn(`Could not load ${path}`, e);
        if (current) setLoaded({ path, data: null });
      },
    );
    return () => {
      current = false;
    };
  }, [api, userId, path, attempt]);

  /**
   * A value, or an update of the latest data (not the data a render saw), so that
   * two answers applied one after the other both stay. An update with nothing
   * loaded for this path changes nothing.
   */
  const setData = useCallback(
    (next: T | null | ((now: T) => T)) =>
      setLoaded((shown) => {
        if (typeof next !== "function") return { path, data: next };
        if (shown?.path !== path || shown.data === null) return shown;
        return { path, data: (next as (now: T) => T)(shown.data) };
      }),
    [path],
  );
  const reload = useCallback(() => setAttempt((n) => n + 1), []);
  return { data: loaded?.path === path ? loaded.data : undefined, setData, reload };
}
