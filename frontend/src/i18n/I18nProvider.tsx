"use client";

import { NextIntlClientProvider } from "next-intl";
import {
  createContext,
  useContext,
  useEffect,
  useSyncExternalStore,
  type ReactNode,
} from "react";
import en from "./messages/en.json";
import hi from "./messages/hi.json";

export type Locale = "hi" | "en";

const STORAGE_KEY = "hunarsetu.locale";
// The profile's language. Kept apart so that it never counts as the user's choice.
const PREFERRED_KEY = "hunarsetu.preferredLocale";
const MESSAGES = { hi, en };

const listeners = new Set<() => void>();

function subscribe(listener: () => void) {
  listeners.add(listener);
  // Another tab changed the language.
  window.addEventListener("storage", listener);
  return () => {
    listeners.delete(listener);
    window.removeEventListener("storage", listener);
  };
}

// A choice that storage refused to keep; it still applies until the page closes.
let unsaved: Locale | null = null;

// Storage can throw: blocked by browser settings, or full.
function storedLocale(): Locale {
  if (unsaved) return unsaved;
  try {
    const stored = localStorage.getItem(STORAGE_KEY) ?? localStorage.getItem(PREFERRED_KEY);
    return stored === "en" ? "en" : "hi";
  } catch {
    return "hi";
  }
}

function setLocale(locale: Locale) {
  try {
    localStorage.setItem(STORAGE_KEY, locale);
    unsaved = null;
  } catch {
    unsaved = locale;
  }
  listeners.forEach((listener) => listener());
}

/** Uses the profile's language until the user picks one with the toggle. */
export function applyPreferredLanguage(language: string | null) {
  if (unsaved || (language !== "hi" && language !== "en")) return;
  try {
    localStorage.setItem(PREFERRED_KEY, language);
  } catch {
    return;
  }
  listeners.forEach((listener) => listener());
}

const LocaleContext = createContext<{
  locale: Locale;
  setLocale: (locale: Locale) => void;
} | null>(null);

export function useLocale() {
  const value = useContext(LocaleContext);
  if (!value) throw new Error("useLocale needs an I18nProvider");
  return value;
}

export function I18nProvider({ children }: { children: ReactNode }) {
  // The exported HTML is Hindi; a stored "en" applies once the page hydrates.
  const locale = useSyncExternalStore(subscribe, storedLocale, () => "hi" as const);

  useEffect(() => {
    document.documentElement.lang = locale;
  }, [locale]);

  return (
    <LocaleContext.Provider value={{ locale, setLocale }}>
      <NextIntlClientProvider
        locale={locale}
        messages={MESSAGES[locale]}
        timeZone="Asia/Kolkata"
      >
        {children}
      </NextIntlClientProvider>
    </LocaleContext.Provider>
  );
}
