"use client";

import { useLocale } from "@/i18n/I18nProvider";
import en from "@/i18n/messages/account/en.json";
import hi from "@/i18n/messages/account/hi.json";

export type AccountMessages = typeof hi;

/**
 * The account, addresses, help and problem screens' own strings, kept out of
 * the app's shared message files (loaded as useSiteMessages loads the public site's).
 */
export function useAccountMessages(): { m: AccountMessages; locale: "hi" | "en" } {
  const { locale } = useLocale();
  return { m: locale === "en" ? en : hi, locale };
}

/** Fills {name}-style slots, as next-intl would. */
export function fill(template: string, values: Record<string, string | number>): string {
  return template.replace(/\{(\w+)\}/g, (slot, key: string) => (key in values ? String(values[key]) : slot));
}
