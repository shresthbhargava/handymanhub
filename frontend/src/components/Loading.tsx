"use client";

import { useTranslations } from "next-intl";

/**
 * Said while something is being read. A whole screen unless `inline`, for a
 * part of one that is already on screen. No spinner: the spec allows one
 * animation, the homepage's.
 */
export function Loading({ inline = false }: { inline?: boolean }) {
  const t = useTranslations("common");
  const status = (
    <p role="status" className="text-muted">
      {t("loading")}
    </p>
  );
  if (inline) return <div className="ds my-6">{status}</div>;
  return <main className="ds mx-auto w-full max-w-2xl px-4 pt-10 pb-20 sm:px-6">{status}</main>;
}
