"use client";

import { useLocale } from "@/i18n/I18nProvider";
import en from "@/i18n/messages/ratings/en.json";
import hi from "@/i18n/messages/ratings/hi.json";

export type RatingsMessages = typeof hi;

/**
 * The customer rating's own strings, kept out of the app's shared message files
 * and loaded only by the screens that show ratings (as useSiteMessages does).
 */
export function useRatingsMessages(): { r: RatingsMessages; locale: "hi" | "en" } {
  const { locale } = useLocale();
  return { r: locale === "en" ? en : hi, locale };
}

/** The message with each {slot} filled in. */
export function fill(message: string, values: Record<string, string | number>): string {
  return message.replace(/\{(\w+)\}/g, (whole, key: string) => (key in values ? String(values[key]) : whole));
}

/** 4.5 as the reader writes it, one decimal. */
export function oneDecimal(value: number, locale: "hi" | "en"): string {
  return new Intl.NumberFormat(`${locale}-IN`, { minimumFractionDigits: 1, maximumFractionDigits: 1 }).format(value);
}
