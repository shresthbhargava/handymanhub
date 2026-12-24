import { useEffect, useState } from "react";
import { openDb } from "./db";
import { useServices } from "./services";

/** data is undefined while loading, and null when there is nothing to show. */
export type Saved<T> = { data: T | null | undefined; offline: boolean };

/**
 * One of the user's own GETs, saved on the phone: the saved answer shows at once
 * and stays when the server can't be reached. It is asked again when the network
 * returns or reloadKey changes; nothing is asked while reloadKey is undefined.
 */
export function useSaved<T>(userId: number, path: string, reloadKey: number | undefined): Saved<T> {
  const { api } = useServices();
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
    const key = `saved:${userId}:${path}`;

    async function load() {
      const saved: T | undefined = await openDb()
        .then((db) => db.get("session", key))
        .catch(() => undefined);
      if (!current) return;
      if (saved !== undefined) setState((shown) => (shown.data === undefined ? { data: saved, offline: false } : shown));
      try {
        // Only with this user's token: the answer is saved under their name.
        const data = await api.request<T>("GET", path, undefined, { asUser: userId, timeoutMs: 30_000 });
        if (!current) return;
        setState({ data, offline: false });
        await openDb()
          .then((db) => db.put("session", data, key))
          .catch((e) => console.warn("Could not save for offline use", e));
      } catch (e) {
        console.warn(`Could not load ${path}`, e);
        if (current) setState({ data: saved ?? null, offline: true });
      }
    }

    void load();
    return () => {
      current = false;
    };
  }, [api, userId, path, reloadKey, reconnects]);

  return state;
}
