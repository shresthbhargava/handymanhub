// @vitest-environment jsdom
import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import en from "@/i18n/messages/en.json";
import hi from "@/i18n/messages/hi.json";
import type { CheckOutcome } from "@/lib/passport/check";
import type { PassportPayload } from "@/lib/passport/verify";
import { VerifyView, type TradeNames } from "./VerifyView";

const payload: PassportPayload = {
  v: 1,
  pid: "AAECAwQFBgcICQoLDA0ODw",
  name: "सुनीता देवी",
  trades: [
    { trade: "ELECTRICIAN", items: 12, mentors: 3 },
    { trade: "PLUMBER", items: 4, mentors: 1 },
  ],
  iat: 1798761600,
  exp: 1806537600,
};
const names: TradeNames = { ELECTRICIAN: { nameEn: "Electrician", nameHi: "इलेक्ट्रीशियन" } };

const LANGUAGES = { hi, en } as const;
type Messages = typeof hi;
type State = CheckOutcome["state"];
const GENUINE: State[] = ["current", "not_current", "expired", "status_unknown"];
const OTHER: State[] = ["key_unknown", "not_issued_here", "browser", "not_genuine"];

const outcome = (state: State): CheckOutcome =>
  GENUINE.includes(state)
    ? { state: state as "current", payload }
    : { state: state as "key_unknown" };

const date = (lang: "hi" | "en", seconds: number) =>
  new Intl.DateTimeFormat(`${lang}-IN`, { dateStyle: "medium", timeZone: "Asia/Kolkata" }).format(seconds * 1000);
const fill = (text: string, values: Record<string, string | number>) =>
  Object.entries(values).reduce((t, [k, v]) => t.replace(`{${k}}`, String(v)), text);

function show(lang: "hi" | "en", view: Parameters<typeof VerifyView>[0]) {
  localStorage.setItem("hunarsetu.locale", lang);
  return render(<VerifyView {...view} />, { wrapper: I18nProvider });
}

const result = (t: Messages, state: State) =>
  screen.getByRole("region", { name: t.verify.state[state as keyof Messages["verify"]["state"]].title });

afterEach(() => {
  cleanup();
  localStorage.clear();
});

describe("VerifyView", () => {
  for (const lang of ["hi", "en"] as const) {
    const t = LANGUAGES[lang];

    for (const state of GENUINE) {
      it(`${state}In${lang}ShowsTheNameOnThePassportAndEachTradesCounts`, () => {
        show(lang, { outcome: outcome(state), tradeNames: names, onPaste: () => {} });

        const region = result(t, state);
        const message = t.verify.state[state].body.replace("{date}", date(lang, payload.iat));
        expect(within(region).getByText(message)).toBeDefined();
        expect(within(region).getByText(t.verify.nameOnPassport, { exact: false })).toBeDefined();
        expect(within(region).getByText(payload.name)).toBeDefined();
        // A known trade by its name in this language, an unknown one by its code.
        const electrician = within(region).getByRole("heading", {
          name: lang === "hi" ? "इलेक्ट्रीशियन" : "Electrician",
        }).parentElement!;
        expect(within(electrician).getByText(fill(t.verify.items, { count: 12 }))).toBeDefined();
        expect(within(electrician).getByText(fill(t.verify.mentors, { count: 3 }))).toBeDefined();
        const plumber = within(region).getByRole("heading", { name: "PLUMBER" }).parentElement!;
        expect(within(plumber).getByText(fill(t.verify.items, { count: 4 }))).toBeDefined();
        expect(within(plumber).getByText(fill(t.verify.mentors, { count: 1 }))).toBeDefined();
        expect(within(region).getByText(fill(t.verify.issued, { date: date(lang, payload.iat) }))).toBeDefined();
        expect(within(region).getByText(fill(t.verify.validUntil, { date: date(lang, payload.exp) }))).toBeDefined();
      });
    }

    for (const state of OTHER) {
      it(`${state}In${lang}SaysSoAndShowsNothingFromThePassport`, () => {
        show(lang, { outcome: outcome(state), tradeNames: names, onPaste: () => {} });

        const region = result(t, state);
        expect(within(region).getByText(t.verify.state[state].body)).toBeDefined();
        expect(screen.queryByText(t.verify.nameOnPassport, { exact: false })).toBeNull();
        expect(screen.queryByText(payload.name)).toBeNull();
      });
    }

    it(`everyStateIn${lang}CarriesTheExperimentalLabelAndTheOfflineNote`, () => {
      for (const view of [...GENUINE, ...OTHER].map(outcome)) {
        show(lang, { outcome: view, tradeNames: {}, onPaste: () => {} });
        expect(screen.getByText(t.score.experimental, { exact: false })).toBeDefined();
        expect(screen.getByText(t.verify.offlineNote)).toBeDefined();
        cleanup();
      }
    });
  }

  it("aTradeCodeThatIsAnObjectPropertyIsShownByItsCode", () => {
    const odd = { ...payload, trades: [{ trade: "constructor", items: 2, mentors: 1 }] };
    show("en", { outcome: { state: "current", payload: odd }, tradeNames: {}, onPaste: () => {} });

    expect(screen.getByRole("heading", { name: "constructor" })).toBeDefined();
  });

  it("theResultIsALiveRegionSoAScreenReaderHearsIt", () => {
    show("en", { outcome: outcome("not_genuine"), tradeNames: {}, onPaste: () => {} });

    expect(result(en, "not_genuine").closest("[aria-live]")?.getAttribute("aria-live")).toBe("polite");
  });

  it("whileCheckingAndWithoutATokenItSaysSo", () => {
    show("en", { outcome: "checking", tradeNames: {}, onPaste: () => {} });
    expect(screen.getByText(en.verify.checking)).toBeDefined();
    cleanup();

    show("en", { outcome: null, tradeNames: {}, onPaste: () => {} });
    expect(screen.getByText(en.verify.noToken)).toBeDefined();
  });

  it("thePasteBoxHandsOverTheTokenFromACodeOrAWholeLink", () => {
    const onPaste = vi.fn();
    show("en", { outcome: null, tradeNames: {}, onPaste });

    const box = screen.getByLabelText(en.verify.paste.label);
    fireEvent.change(box, { target: { value: "  https://hunarsetu.example/verify/#aaa.bbb.ccc \n" } });
    fireEvent.click(screen.getByRole("button", { name: en.verify.paste.submit }));
    fireEvent.change(box, { target: { value: "ddd.eee.fff" } });
    fireEvent.click(screen.getByRole("button", { name: en.verify.paste.submit }));

    expect(onPaste.mock.calls).toEqual([["aaa.bbb.ccc"], ["ddd.eee.fff"]]);
  });
});
