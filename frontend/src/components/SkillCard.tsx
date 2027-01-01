"use client";

import { useTranslations } from "next-intl";
import { useLocale } from "@/i18n/I18nProvider";
import type { SkillCardDto } from "@/lib/api/types";
import type { Saved } from "@/lib/useSaved";
import { ExperimentalLabel } from "./ExperimentalLabel";
import { OfflineNote } from "./OfflineNote";

/** The effective number of items a task needs before it has a level (spec 4.5). */
const ENOUGH_N_EFF = 3;

export function SkillCard({ card, className }: { card: Saved<SkillCardDto>; className?: string }) {
  const t = useTranslations("score");
  const { locale } = useLocale();
  const trades = card.data?.trades;

  return (
    // The worker's own record: a real object, so a card, with the passport's
    // measuring-tape edge under its band.
    <section
      aria-labelledby="skill-card-title"
      className={`mt-10 overflow-hidden rounded-lg border border-line bg-surface ${className ?? ""}`.trim()}
    >
      <div className="bg-foot px-5 pt-3.5 pb-3 text-on-foot">
        <h2 id="skill-card-title" className="text-lg font-bold">
          {t("cardTitle")}
        </h2>
      </div>
      <div aria-hidden="true" className="ruler h-3 bg-helmet [--ruler-color:var(--color-site-slate)]" />
      <div className="px-5 pt-2 pb-5">
        <OfflineNote {...card} />
        {trades?.length === 0 && <p className="mt-3 font-display text-lg font-bold">{t("notEnough")}</p>}
        {trades && trades.length > 0 && (
          <ul className="divide-y divide-line">
            {trades.map((trade) => {
              const best = Math.max(0, ...trade.tasks.map((task) => task.nEff));
              const enough = trade.level !== "NOT_ENOUGH_EVIDENCE";
              return (
                <li key={trade.tradeCode} className="grid gap-1.5 py-4">
                  <h3 className="text-lg">{locale === "hi" ? trade.nameHi : trade.nameEn}</h3>
                  <p className={enough ? "font-semibold text-ink" : "text-muted"}>
                    {enough ? t(`level.${trade.level}`) : t("notEnough")}
                  </p>
                  <progress
                    aria-label={t("strength")}
                    max={1}
                    value={Math.min(1, best / ENOUGH_N_EFF)}
                    className={
                      "mt-1 block h-2.5 w-full appearance-none overflow-hidden rounded-full bg-ink/10 " +
                      "[&::-webkit-progress-bar]:bg-ink/10 [&::-webkit-progress-value]:rounded-full " +
                      "[&::-webkit-progress-value]:bg-ok [&::-moz-progress-bar]:bg-ok"
                    }
                  />
                  <p className="text-sm text-muted">{t("evidenceCount", { count: trade.evidenceCount })}</p>
                  {/* In each block, so that it is on screen with that level. */}
                  <ExperimentalLabel />
                </li>
              );
            })}
          </ul>
        )}
        {!trades?.length && <ExperimentalLabel className="mt-2" />}
      </div>
    </section>
  );
}
