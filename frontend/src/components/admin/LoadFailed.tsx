"use client";

import { useTranslations } from "next-intl";
import { Button } from "@/components/ui/Button";
import { RetryIcon } from "@/components/ui/icons";
import { Notice } from "@/components/ui/Notice";

export function LoadFailed({ retry }: { retry: () => void }) {
  const t = useTranslations("admin");
  return (
    <div className="mt-5 grid justify-items-start gap-4">
      <Notice tone="offline" role="alert">
        {t("loadFailed")}
      </Notice>
      <Button variant="secondary" onClick={retry}>
        <RetryIcon className="size-5 shrink-0" />
        {t("retry")}
      </Button>
    </div>
  );
}
