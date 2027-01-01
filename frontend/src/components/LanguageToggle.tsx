"use client";

import { useTranslations } from "next-intl";
import { useLocale } from "@/i18n/I18nProvider";
import { GlobeIcon } from "./ui/icons";

/** Switches between Hindi and English. It is labelled in the language it switches to. */
export function LanguageToggle({ className }: { className?: string }) {
  const t = useTranslations("common");
  const { locale, setLocale } = useLocale();
  const other = locale === "hi" ? "en" : "hi";
  return (
    <button type="button" className={className} onClick={() => setLocale(other)}>
      <GlobeIcon className="size-5 shrink-0" /> <span lang={other}>{t("switchLanguage")}</span>
    </button>
  );
}
