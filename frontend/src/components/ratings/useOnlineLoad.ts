"use client";

import { useCallback, useEffect, useState } from "react";

export type Loaded<T> = { state: "loading" } | { state: "done"; data: T } | { state: "failed"; error: unknown };

/** Reads once, and again on `retry`. Online only: nothing is kept on the phone. */
export function useOnlineLoad<T>(load: () => Promise<T>): [Loaded<T>, () => void] {
  const [attempt, setAttempt] = useState(0);
  const [result, setResult] = useState<{ attempt: number; load: unknown; loaded: Loaded<T> } | null>(null);

  useEffect(() => {
    let current = true;
    load().then(
      (data) => current && setResult({ attempt, load, loaded: { state: "done", data } }),
      (error) => current && setResult({ attempt, load, loaded: { state: "failed", error } }),
    );
    return () => {
      current = false;
    };
  }, [load, attempt]);

  const retry = useCallback(() => setAttempt((n) => n + 1), []);
  const fresh = result && result.attempt === attempt && result.load === load;
  return [fresh ? result.loaded : { state: "loading" }, retry];
}
