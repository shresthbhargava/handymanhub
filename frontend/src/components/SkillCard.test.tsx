// @vitest-environment jsdom
import { cleanup, render, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { I18nProvider } from "@/i18n/I18nProvider";
import hi from "@/i18n/messages/hi.json";
import type { Level, SkillCardDto } from "@/lib/api/types";
import { SkillCard } from "./SkillCard";

const trade = (nameHi: string, level: Level, evidenceCount: number, nEff: number) => ({
  tradeCode: nameHi,
  nameEn: nameHi,
  nameHi,
  level,
  tradeScore: level === "NOT_ENOUGH_EVIDENCE" ? null : 0.6,
  safetyCapped: false,
  evidenceCount,
  tasks: [{ code: "T", nameEn: "T", nameHi: "T", score: 0.6, nEff, levelShown: nEff >= 3 }],
});

const card = (trades: SkillCardDto["trades"]) => ({
  data: { formulaVersion: "vci-2", experimental: true, trades },
  offline: false,
});

/** The block under a trade's heading. */
const block = (name: string) => screen.getByRole("heading", { name }).parentElement!;
const bar = (name: string) => within(block(name)).getByRole("progressbar", { name: hi.score.strength });
const counted = (n: number) => hi.score.evidenceCount.replace("{count}", String(n));

afterEach(cleanup);

describe("SkillCard", () => {
  it("showsLevelBarAndCountOrNotEnoughAndCountEachWithTheLabel", () => {
    const trades = [trade("वायरिंग", "LEVEL_2", 5, 4), trade("प्लंबिंग", "NOT_ENOUGH_EVIDENCE", 2, 1.5)];

    render(<SkillCard card={card(trades)} />, { wrapper: I18nProvider });

    expect(within(block("वायरिंग")).getByText(hi.score.level.LEVEL_2)).toBeDefined();
    expect(within(block("वायरिंग")).getByText(counted(5))).toBeDefined();
    expect(bar("वायरिंग").getAttribute("value")).toBe("1");

    expect(within(block("प्लंबिंग")).getByText(hi.score.notEnough)).toBeDefined();
    expect(within(block("प्लंबिंग")).getByText(counted(2))).toBeDefined();
    expect(bar("प्लंबिंग").getAttribute("value")).toBe("0.5");
    // The count is the only number: no level, score or percentage.
    expect(block("प्लंबिंग").textContent!.match(/\d+/g)).toEqual(["2"]);

    // One beside each level, not one somewhere below them all.
    for (const name of ["वायरिंग", "प्लंबिंग"]) {
      expect(within(block(name)).getByText(hi.score.experimental, { exact: false })).toBeDefined();
    }
    expect(screen.getAllByText(hi.score.experimental, { exact: false })).toHaveLength(2);
  });

  it("isStillLabelledWithNoTradesYet", () => {
    render(<SkillCard card={card([])} />, { wrapper: I18nProvider });

    expect(screen.getByText(hi.score.notEnough)).toBeDefined();
    expect(screen.getAllByText(hi.score.experimental, { exact: false })).toHaveLength(1);
  });
});
