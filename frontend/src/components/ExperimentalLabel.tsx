"use client";

import { useTranslations } from "next-intl";

/** Belongs wherever a score or a level is shown: none of them is a certification. */
export function ExperimentalLabel() {
  const t = useTranslations("score");
  return (
    <p className="experimental">
      <span aria-hidden="true">🧪</span> {t("experimental")}
    </p>
  );
}
