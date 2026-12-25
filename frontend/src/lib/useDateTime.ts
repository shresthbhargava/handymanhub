import { useLocale } from "@/i18n/I18nProvider";

/** Formats a server instant in the reader's language and the phone's time zone. */
export function useDateTime() {
  const { locale } = useLocale();
  const format = new Intl.DateTimeFormat(`${locale}-IN`, { dateStyle: "medium", timeStyle: "short" });
  return (instant: string) => format.format(new Date(instant));
}
