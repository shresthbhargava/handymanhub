"use client";

import { useTranslations } from "next-intl";
import type { Saved } from "@/lib/useSaved";

/** Says so when what is shown, or missing, is down to having no connection. */
export function OfflineNote({ data, offline }: Saved<unknown>) {
  const t = useTranslations("results");
  if (!offline) return null;
  return (
    <p role="status">
      <span aria-hidden="true">📵</span> {t(data === null ? "offline" : "offlineSaved")}
    </p>
  );
}
