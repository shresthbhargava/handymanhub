"use client";

import { useLocale } from "@/i18n/I18nProvider";
import en from "@/i18n/messages/search/en.json";
import hi from "@/i18n/messages/search/hi.json";

export type SearchMessages = typeof hi;

/**
 * The find-workers screen's own strings, kept out of the app's shared message
 * files (loaded as useCustomerHomeMessages loads the services home's).
 */
export function useSearchMessages(): { m: SearchMessages; locale: "hi" | "en" } {
  const { locale } = useLocale();
  return { m: locale === "en" ? en : hi, locale };
}
