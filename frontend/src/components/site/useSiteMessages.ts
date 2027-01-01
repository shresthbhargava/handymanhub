"use client";

import { useLocale } from "@/i18n/I18nProvider";
import en from "@/i18n/messages/site/en.json";
import hi from "@/i18n/messages/site/hi.json";

export type SiteMessages = typeof hi;

/**
 * Loads public-site-only translations without inflating the app's main
 * message bundle in I18nProvider.
 */
export function useSiteMessages(): { s: SiteMessages; locale: "hi" | "en" } {
  const { locale } = useLocale();
  return { s: locale === "en" ? en : hi, locale };
}

