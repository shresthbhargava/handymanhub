"use client";

import { useTranslations } from "next-intl";

export function LoadFailed({ retry }: { retry: () => void }) {
  const t = useTranslations("admin");
  return (
    <>
      <p role="alert">
        <span aria-hidden="true">📵</span> {t("loadFailed")}
      </p>
      <button type="button" onClick={retry}>
        <span aria-hidden="true">🔁</span> {t("retry")}
      </button>
    </>
  );
}
