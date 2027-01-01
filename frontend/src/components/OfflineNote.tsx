"use client";

import { useTranslations } from "next-intl";
import type { Saved } from "@/lib/useSaved";
import { Notice } from "./ui/Notice";

/** Says so when what is shown, or missing, is down to having no connection. */
export function OfflineNote({ data, offline }: Saved<unknown>) {
  const t = useTranslations("results");
  if (!offline) return null;
  return (
    <Notice tone="offline" role="status" className="mt-3">
      {t(data === null ? "offline" : "offlineSaved")}
    </Notice>
  );
}
