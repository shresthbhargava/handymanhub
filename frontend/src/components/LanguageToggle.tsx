"use client";

import { useTranslations } from "next-intl";
import { useLocale } from "@/i18n/I18nProvider";

/** Switches between Hindi and English. It is labelled in the language it switches to. */
export function LanguageToggle() {
  const t = useTranslations("common");
  const { locale, setLocale } = useLocale();
  const other = locale === "hi" ? "en" : "hi";
  return (
    <button type="button" onClick={() => setLocale(other)}>
      <span aria-hidden="true">🌐</span> <span lang={other}>{t("switchLanguage")}</span>
    </button>
  );
}
