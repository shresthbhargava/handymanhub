"use client";

import { useLocale } from "@/i18n/I18nProvider";
import en from "@/i18n/messages/ratings/link/en.json";
import hi from "@/i18n/messages/ratings/link/hi.json";

/** Just the names of the links to the ratings screens: the homes load nothing more of them. */
export function useRatingsLink(): typeof hi {
  const { locale } = useLocale();
  return locale === "en" ? en : hi;
}
