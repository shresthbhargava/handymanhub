import { describe, expect, it } from "vitest";
import { loadTradeNames, TRADE_NAMES_STORAGE_KEY, tradeName } from "./tradeNames";

const API = "https://api.example.test";
const TRADES = [
  { id: 1, code: "ELECTRICIAN", nameEn: "Electrician", nameHi: "इलेक्ट्रीशियन" },
  { id: 2, code: "PLUMBER", nameEn: "Plumber", nameHi: "प्लंबर" },
  { id: 3, code: 7, nameEn: "Broken" },
];
const NAMES = {
  ELECTRICIAN: { nameEn: "Electrician", nameHi: "इलेक्ट्रीशियन" },
  PLUMBER: { nameEn: "Plumber", nameHi: "प्लंबर" },
};

function storage(initial?: string) {
  const store = new Map<string, string>(initial ? [[TRADE_NAMES_STORAGE_KEY, initial]] : []);
  return { store, storage: { getItem: (k: string) => store.get(k) ?? null, setItem: (k: string, v: string) => void store.set(k, v) } };
}

describe("loadTradeNames", () => {
  it("readsThePublicTradeListWithPlainFetchAndKeepsIt", async () => {
    const { store, storage: kept } = storage();
    const calls: [string, RequestInit | undefined][] = [];
    const fetch = (async (url: string, init?: RequestInit) => {
      calls.push([url, init]);
      return Response.json(TRADES);
    }) as typeof globalThis.fetch;

    expect(await loadTradeNames({ apiBase: API, fetch, storage: kept })).toEqual(NAMES);
    expect(calls.map(([url, init]) => [url, init?.credentials])).toEqual([[`${API}/api/v1/trades`, "omit"]]);
    expect(JSON.parse(store.get(TRADE_NAMES_STORAGE_KEY)!)).toEqual(NAMES);
  });

  it("offlineUsesTheKeptNamesOrNone", async () => {
    const fetch = (async () => {
      throw new TypeError("Failed to fetch");
    }) as typeof globalThis.fetch;

    expect(await loadTradeNames({ apiBase: API, fetch, storage: storage(JSON.stringify(NAMES)).storage })).toEqual(NAMES);
    expect(await loadTradeNames({ apiBase: API, fetch, storage: storage().storage })).toEqual({});
    expect(await loadTradeNames({ apiBase: API, fetch, storage: storage("{").storage })).toEqual({});
  });

  it("codesThatAreObjectPropertiesAreOrdinaryNames", async () => {
    const odd = [
      { code: "__proto__", nameEn: "Proto", nameHi: "प्रोटो" },
      { code: "constructor", nameEn: "Builder", nameHi: "निर्माता" },
    ];
    const fetch = (async () => Response.json(odd)) as typeof globalThis.fetch;

    const names = await loadTradeNames({ apiBase: API, fetch, storage: storage().storage });
    expect(Object.hasOwn(names, "__proto__")).toBe(true);
    expect(names["__proto__"]).toEqual({ nameEn: "Proto", nameHi: "प्रोटो" });
    expect(names["constructor"]).toEqual({ nameEn: "Builder", nameHi: "निर्माता" });
    expect(tradeName(names, "toString", "en")).toBe("toString");
    expect(tradeName(names, "constructor", "hi")).toBe("निर्माता");
  });
});
