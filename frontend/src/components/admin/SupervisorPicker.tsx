"use client";

import { useTranslations } from "next-intl";
import { useLocale } from "@/i18n/I18nProvider";
import type { MentorSummary, TradeResponse } from "@/lib/api/types";
import type { Problem } from "@/lib/onboarding";
import { only, Select } from "./fields";

/** The value of the option that opens a new trade's fields. */
export const NEW_TRADE = "new";

export function TradeSelect(props: {
  trades: TradeResponse[];
  value: string;
  onChange: (value: string) => void;
  problems?: Problem[];
  /** Offers a new trade after the list. */
  allowNew?: boolean;
}) {
  const t = useTranslations("admin");
  const { locale } = useLocale();
  const { trades, allowNew, ...select } = props;
  return (
    <Select label={t("trade")} {...select}>
      <option value="">{t("chooseTrade")}</option>
      {trades.map((trade) => (
        <option key={trade.id} value={trade.id}>
          {locale === "hi" ? trade.nameHi : trade.nameEn}
        </option>
      ))}
      {allowNew && <option value={NEW_TRADE}>{t("newTradeOption")}</option>}
    </Select>
  );
}

type Props = {
  trades: TradeResponse[];
  mentors: MentorSummary[];
  tradeId: string;
  mentorId: string;
  /** What the unchosen option says. */
  emptyLabel: string;
  onChange: (tradeId: string, mentorId: string) => void;
  problems: Problem[];
};

/** A trade, then one of that trade's mentors. */
export function SupervisorPicker({ trades, mentors, tradeId, mentorId, emptyLabel, onChange, problems }: Props) {
  const t = useTranslations("admin");
  return (
    <>
      <TradeSelect trades={trades} value={tradeId} onChange={(trade) => onChange(trade, "")} />
      <Select
        label={t("supervisor")}
        value={mentorId}
        onChange={(mentor) => onChange(tradeId, mentor)}
        problems={only(problems, "supervisor")}
      >
        <option value="">{emptyLabel}</option>
        {mentors
          .filter((mentor) => String(mentor.tradeId) === tradeId)
          .map((mentor) => (
            <option key={mentor.mentorProfileId} value={mentor.mentorProfileId}>
              {mentor.name}
            </option>
          ))}
      </Select>
    </>
  );
}
