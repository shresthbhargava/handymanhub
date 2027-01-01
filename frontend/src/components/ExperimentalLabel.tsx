"use client";

import { useTranslations } from "next-intl";
import { FlaskIcon } from "./ui/icons";

/** Belongs wherever a score or a level is shown: none of them is a certification. */
export function ExperimentalLabel({ className }: { className?: string }) {
  const t = useTranslations("score");
  // "experimental" names it for the end-to-end tests (main > .experimental).
  return (
    <p className={`experimental flex items-start gap-1.5 text-sm text-muted ${className ?? ""}`.trim()}>
      <FlaskIcon className="mt-px size-4.5 shrink-0" />
      {t("experimental")}
    </p>
  );
}
