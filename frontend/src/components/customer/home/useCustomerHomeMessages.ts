"use client";

import { useLocale } from "@/i18n/I18nProvider";
import en from "@/i18n/messages/customerHome/en.json";
import hi from "@/i18n/messages/customerHome/hi.json";

export type CustomerHomeMessages = typeof hi;

/**
 * The services home's own strings, kept out of the app's shared message files
 * (loaded as useSiteMessages loads the public site's).
 */
export function useCustomerHomeMessages(): { m: CustomerHomeMessages; locale: "hi" | "en" } {
  const { locale } = useLocale();
  return { m: locale === "en" ? en : hi, locale };
}
