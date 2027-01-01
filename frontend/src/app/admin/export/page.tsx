"use client";

import { useTranslations } from "next-intl";
import { useRef, useState } from "react";
import { AdminScreen } from "@/components/admin/AdminScreen";
import { exportFileName, exportPath, exportProblem, saveBlob, type ExportKind } from "@/lib/adminData";
import { Button } from "@/components/ui/Button";
import { DownloadIcon } from "@/components/ui/icons";
import { useServices } from "@/lib/services";
import { Notice } from "@/components/ui/Notice";

export default function ExportPage() {
  return <AdminScreen title="export">{(userId) => <Export userId={userId} />}</AdminScreen>;
}

const FILES = [
  { kind: "competency", label: "downloadCompetency" },
  { kind: "ratings", label: "downloadRatings" },
  { kind: "bias-model", label: "downloadBiasModel" },
] as const;

type Outcome = { saved: string } | { problem: ReturnType<typeof exportProblem> };

/**
 * Each file is fetched with the admin's token, then saved through a Blob URL: a
 * plain link would be sent without the token. Nothing is kept on the device.
 */
function Export({ userId }: { userId: number }) {
  const t = useTranslations("admin");
  const { api } = useServices();
  const [busy, setBusy] = useState<ExportKind | null>(null);
  const [outcome, setOutcome] = useState<Outcome | null>(null);
  // State lags a double tap; this doesn't.
  const running = useRef(false);

  async function download(kind: ExportKind) {
    if (running.current) return;
    running.current = true;
    setBusy(kind);
    setOutcome(null);
    try {
      const blob = await api.download(exportPath(kind), { asUser: userId, timeoutMs: 120_000 });
      const name = exportFileName(kind);
      saveBlob(blob, name);
      setOutcome({ saved: name });
    } catch (e) {
      console.warn(`Could not download ${exportPath(kind)}`, e);
      setOutcome({ problem: exportProblem(e) });
    }
    running.current = false;
    setBusy(null);
  }

  return (
    <>
      <p className="mt-2 max-w-prose text-muted">{t("exportHelp")}</p>
      <ul className="mt-6 grid max-w-xl gap-3">
        {FILES.map(({ kind, label }) => (
          <li key={kind}>
            <Button
              variant="secondary"
              disabled={busy !== null}
              onClick={() => void download(kind)}
              className="w-full justify-start text-start"
            >
              <DownloadIcon className="size-5 shrink-0" />
              {t(busy === kind ? "downloading" : label)}
            </Button>
          </li>
        ))}
      </ul>
      <div className="mt-5 max-w-xl">
        {outcome && "saved" in outcome && (
          <Notice tone="ok" role="status">
            {t("downloaded", { file: outcome.saved })}
          </Notice>
        )}
        {outcome && "problem" in outcome && (
          <Notice tone="danger" role="alert">
            {outcome.problem === "exportNotConfigured" || outcome.problem === "exportUnavailable"
              ? t(outcome.problem)
              : t(`problems.${outcome.problem}`)}
          </Notice>
        )}
      </div>
    </>
  );
}
