"use client";

import { useTranslations } from "next-intl";
import { useLocale } from "@/i18n/I18nProvider";
import type { SkillCardDto } from "@/lib/api/types";
import type { Saved } from "@/lib/useSaved";
import { ExperimentalLabel } from "./ExperimentalLabel";
import { OfflineNote } from "./OfflineNote";

/** The effective number of items a task needs before it has a level (spec 4.5). */
const ENOUGH_N_EFF = 3;

export function SkillCard({ card }: { card: Saved<SkillCardDto> }) {
  const t = useTranslations("score");
  const { locale } = useLocale();
  const trades = card.data?.trades;

  return (
    <section aria-labelledby="skill-card-title">
      <h2 id="skill-card-title">{t("cardTitle")}</h2>
      <OfflineNote {...card} />
      {trades?.length === 0 && <p>{t("notEnough")}</p>}
      {trades?.map((trade) => {
        const best = Math.max(0, ...trade.tasks.map((task) => task.nEff));
        const enough = trade.level !== "NOT_ENOUGH_EVIDENCE";
        return (
          <div key={trade.tradeCode} className="trade">
            <h3>{locale === "hi" ? trade.nameHi : trade.nameEn}</h3>
            <p className="level">{enough ? t(`level.${trade.level}`) : t("notEnough")}</p>
            <progress aria-label={t("strength")} max={1} value={Math.min(1, best / ENOUGH_N_EFF)} />
            <p>{t("evidenceCount", { count: trade.evidenceCount })}</p>
            {/* In each block, so that it is on screen with that level. */}
            <ExperimentalLabel />
          </div>
        );
      })}
      {!trades?.length && <ExperimentalLabel />}
    </section>
  );
}
