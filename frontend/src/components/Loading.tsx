"use client";

import { useTranslations } from "next-intl";

export function Loading() {
  const t = useTranslations("common");
  return (
    <main>
      <p role="status">{t("loading")}</p>
    </main>
  );
}
