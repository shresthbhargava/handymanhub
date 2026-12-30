import { useEffect, useState } from "react";
import { useServices } from "./services";

/**
 * data is undefined while loading, and null when there is nothing to show.
 * answeredKey is the reloadKey of the last request the server answered, or failed to.
 */
export type Saved<T> = { data: T | null | undefined; offline: boolean; answeredKey?: number };

/**
 * One of the user's own GETs, saved on the phone: the saved answer shows at once
 * and stays when the server can't be reached. It is asked again when the network
 * returns or reloadKey changes; nothing is asked while reloadKey is undefined.
 */
export function useSaved<T>(userId: number, path: string, reloadKey: number | undefined): Saved<T> {
  const { api, session } = useServices();
  const [state, setState] = useState<Saved<T>>({ data: undefined, offline: false });
  const [reconnects, setReconnects] = useState(0);

  useEffect(() => {
    const online = () => setReconnects((n) => n + 1);
    window.addEventListener("online", online);
    return () => window.removeEventListener("online", online);
  }, []);

  useEffect(() => {
    if (reloadKey === undefined) return;
    let current = true;

    async function load() {
      const saved = await session.loadSaved<T>(userId, path).catch(() => undefined);
      if (!current) return;
      if (saved !== undefined) setState((shown) => (shown.data === undefined ? { data: saved, offline: false } : shown));
      try {
        // Only with this user's token: the answer is saved under their name.
        const data = await api.request<T>("GET", path, undefined, { asUser: userId, timeoutMs: 30_000 });
        if (!current) return;
        setState({ data, offline: false, answeredKey: reloadKey });
        await session
          .keepSaved(userId, path, data)
          .catch((e) => console.warn("Could not save for offline use", e));
      } catch (e) {
        console.warn(`Could not load ${path}`, e);
        if (current) setState({ data: saved ?? null, offline: true, answeredKey: reloadKey });
      }
    }

    void load();
    return () => {
      current = false;
    };
  }, [api, session, userId, path, reloadKey, reconnects]);

  return state;
}
