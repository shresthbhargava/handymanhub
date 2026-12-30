/** Trade names from /api/v1/trades, by code. A trade missing here is shown by its code. */
export type TradeNames = Record<string, { nameEn: string; nameHi: string }>;

/** Where this device keeps the trade names, for checking offline later. */
export const TRADE_NAMES_STORAGE_KEY = "hunarsetu.tradeNames";

type Deps = { apiBase: string; fetch: typeof fetch; storage: Pick<Storage, "getItem" | "setItem"> | null };

const isName = (value: unknown): value is { nameEn: string; nameHi: string } =>
  typeof (value as { nameEn?: unknown })?.nameEn === "string" &&
  typeof (value as { nameHi?: unknown })?.nameHi === "string";

function kept(storage: Deps["storage"]): TradeNames {
  try {
    const names: unknown = JSON.parse(storage?.getItem(TRADE_NAMES_STORAGE_KEY) ?? "{}");
    return typeof names === "object" && names !== null ? (names as TradeNames) : {};
  } catch {
    return {};
  }
}

/** The public catalogue's trade names by code; those kept here when offline; else none. */
export async function loadTradeNames({ apiBase, fetch, storage }: Deps): Promise<TradeNames> {
  try {
    const response = await fetch(`${apiBase}/api/v1/trades`, {
      credentials: "omit",
      signal: AbortSignal.timeout(10_000),
    });
    if (!response.ok) return kept(storage);
    const trades: unknown = await response.json();
    if (!Array.isArray(trades)) return kept(storage);
    // No prototype: a code such as "__proto__" is just a key.
    const names: TradeNames = Object.create(null);
    for (const trade of trades) {
      const code: unknown = trade?.code;
      if (typeof code === "string" && isName(trade)) names[code] = { nameEn: trade.nameEn, nameHi: trade.nameHi };
    }
    try {
      storage?.setItem(TRADE_NAMES_STORAGE_KEY, JSON.stringify(names));
    } catch {
      // Storage full or blocked: the names still show now.
    }
    return names;
  } catch {
    return kept(storage);
  }
}

/** The trade's name in this language, or its code. Own entries only: "constructor" is a code, not Object's. */
export function tradeName(names: TradeNames, code: string, locale: "hi" | "en"): string {
  const name: unknown = Object.hasOwn(names, code) ? names[code] : undefined;
  if (!isName(name)) return code;
  return locale === "hi" ? name.nameHi : name.nameEn;
}
