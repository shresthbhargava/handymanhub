"use client";

import { useEffect, useState, useSyncExternalStore } from "react";
import { VerifyView } from "@/components/VerifyView";
import { API_BASE_URL } from "@/lib/api/client";
import { browserCanVerify, checkPassport, parseKeys, type CheckDeps, type CheckOutcome } from "@/lib/passport/check";
import { loadTradeNames, type TradeNames } from "@/lib/passport/tradeNames";

// The token travels in the fragment (/verify/#<token>), which browsers never
// send to a server. Only its pid leaves this device, to ask for its status.
function subscribe(listener: () => void) {
  window.addEventListener("hashchange", listener);
  return () => window.removeEventListener("hashchange", listener);
}
const fragment = () => window.location.hash.replace(/^#/, "").trim();

function storage(): Storage | null {
  try {
    return window.localStorage;
  } catch {
    return null;
  }
}

/**
 * Keys built in at build time (NEXT_PUBLIC_PASSPORT_KEYS, as /passport/keys
 * answers), if any. parseKeys drops the public RFC 8032 test key in a
 * production build, here as for keys fetched or kept on this device.
 */
function bundledKeys() {
  try {
    return parseKeys(JSON.parse(process.env.NEXT_PUBLIC_PASSPORT_KEYS ?? "null")) ?? undefined;
  } catch {
    return undefined;
  }
}

function deps(): CheckDeps {
  return {
    apiBase: API_BASE_URL,
    // Plain fetch, never the app's client: no login is sent, and nothing
    // here can send the visitor to /login/.
    fetch: (...args) => window.fetch(...args),
    storage: storage(),
    now: () => Date.now(),
    canVerify: browserCanVerify,
    bundled: bundledKeys(),
  };
}

/** Public: checks a skill passport on this device. */
export default function VerifyPage() {
  // undefined until the page has read its address.
  const token = useSyncExternalStore(subscribe, fragment, () => undefined);
  const [checked, setChecked] = useState<{ token: string; outcome: CheckOutcome } | null>(null);
  const [tradeNames, setTradeNames] = useState<TradeNames>({});

  useEffect(() => {
    if (!token) return;
    let current = true;
    void checkPassport(token, deps()).then((outcome) => {
      if (current) setChecked({ token, outcome });
    });
    return () => {
      current = false;
    };
  }, [token]);

  useEffect(() => {
    void loadTradeNames({ apiBase: API_BASE_URL, fetch: (...args) => window.fetch(...args), storage: storage() }).then(
      setTradeNames,
    );
  }, []);

  const outcome =
    token === undefined ? "checking" : !token ? null : checked?.token === token ? checked.outcome : "checking";
  return (
    <VerifyView
      outcome={outcome}
      tradeNames={tradeNames}
      onPaste={(pasted) => {
        // Into the fragment as if scanned: still never sent to the server.
        window.location.hash = pasted;
      }}
    />
  );
}
