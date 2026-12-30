"use client";

import { useTranslations } from "next-intl";
import { useRef, useState } from "react";
import { AdminScreen } from "@/components/admin/AdminScreen";
import { exportFileName, exportPath, exportProblem, saveBlob, type ExportKind } from "@/lib/adminData";
import { useServices } from "@/lib/services";

export default function ExportPage() {
  return <AdminScreen title="export">{(userId) => <Export userId={userId} />}</AdminScreen>;
}

const FILES = [
  { kind: "competency", icon: "📊", label: "downloadCompetency" },
  { kind: "ratings", icon: "📝", label: "downloadRatings" },
  { kind: "bias-model", icon: "⚖️", label: "downloadBiasModel" },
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
      <p>{t("exportHelp")}</p>
      <div className="menu">
        {FILES.map(({ kind, icon, label }) => (
          <button key={kind} type="button" disabled={busy !== null} onClick={() => void download(kind)}>
            <span aria-hidden="true">{icon}</span> {t(busy === kind ? "downloading" : label)}
          </button>
        ))}
      </div>
      {outcome && "saved" in outcome && (
        <p role="status">
          <span aria-hidden="true">✅</span> {t("downloaded", { file: outcome.saved })}
        </p>
      )}
      {outcome && "problem" in outcome && (
        <p role="alert">
          <span aria-hidden="true">⚠️</span>{" "}
          {outcome.problem === "exportNotConfigured" || outcome.problem === "exportUnavailable"
            ? t(outcome.problem)
            : t(`problems.${outcome.problem}`)}
        </p>
      )}
    </>
  );
}
