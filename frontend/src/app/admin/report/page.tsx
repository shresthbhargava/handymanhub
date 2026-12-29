"use client";

import { useTranslations } from "next-intl";
import { useId, useRef, useState } from "react";
import { AdminScreen } from "@/components/admin/AdminScreen";
import { LoadFailed } from "@/components/admin/LoadFailed";
import { useOnline } from "@/components/admin/useOnline";
import { hoursText, REPORT_DAYS, reportFileName, saveBlob, type ReportDays } from "@/lib/adminData";
import type { OpsReportDto } from "@/lib/api/types";
import { problemsFrom, type Problem } from "@/lib/onboarding";
import { useServices } from "@/lib/services";
import { useDateTime } from "@/lib/useDateTime";

export default function ReportPage() {
  return <AdminScreen title="report">{(userId) => <Report userId={userId} />}</AdminScreen>;
}

/** The order the figures are shown in: the period's first, then those as of now. */
const FIGURES = [
  "evidenceSubmitted",
  "assessmentsRecorded",
  "practicalTestsRecorded",
  "consentWithdrawals",
  "openAssignments",
  "overdueAssignments",
  "needsSecondRater",
  "staleDrafts",
] as const;

/** The model runs nightly; a little over a day gives the run time to finish. */
const STALE_AFTER_MS = 25 * 60 * 60 * 1000;

const missedANight = (computedAt: string, to: string) =>
  Date.parse(to) - Date.parse(computedAt) > STALE_AFTER_MS;

/** The coordinator's weekly report. Online only: it names mentors. */
function Report({ userId }: { userId: number }) {
  const t = useTranslations("admin");
  const tCommon = useTranslations("common");
  const [days, setDays] = useState<ReportDays>(7);
  const report = useOnline<OpsReportDto>(userId, `/api/v1/admin/ops-report?days=${days}`);
  const format = useDateTime();

  let body;
  if (report.data === null) body = <LoadFailed retry={report.reload} />;
  else if (!report.data) body = <p role="status">{tCommon("loading")}</p>;
  else {
    const r = report.data;
    body = (
      <>
        <p>{t("reportWindow", { from: format(r.from), to: format(r.to) })}</p>
        <ul className="rows" aria-label={t("reportFigures")}>
          {FIGURES.map((figure) => (
            <li key={figure}>
              <span>{t(`figures.${figure}`)}</span> <strong>{r[figure]}</strong>
            </li>
          ))}
        </ul>
        <p>{t("nowNote")}</p>
        <p>{r.biasModel === "none" ? t("biasModelNone") : t("biasModel", { model: r.biasModel })}</p>
        {r.biasModelComputedAt && <p>{t("biasModelComputedAt", { time: format(r.biasModelComputedAt) })}</p>}
        {r.biasModelComputedAt && missedANight(r.biasModelComputedAt, r.to) && (
          <p role="status">
            <span aria-hidden="true">⚠️</span> {t("biasModelStale")}
          </p>
        )}
        <Turnaround turnaround={r.turnaround} />
      </>
    );
  }

  return (
    <>
      <p>{t("reportHelp")}</p>
      <div className="menu" role="group" aria-label={t("reportPeriod")}>
        {REPORT_DAYS.map((d) => (
          <button key={d} type="button" aria-pressed={d === days} onClick={() => setDays(d)}>
            {t("reportDays", { days: d })}
          </button>
        ))}
      </div>
      {body}
      <Download userId={userId} days={days} />
    </>
  );
}

function Turnaround({ turnaround }: { turnaround: OpsReportDto["turnaround"] }) {
  const t = useTranslations("admin");
  const id = useId();
  const overall = hoursText(turnaround.medianHours);
  return (
    <section aria-labelledby={id}>
      <h2 id={id}>{t("turnaround")}</h2>
      <p>{t("turnaroundHelp")}</p>
      <p>
        {overall === null
          ? t("turnaroundNone")
          : t("turnaroundOverall", { hours: overall, count: turnaround.assessments })}
      </p>
      {turnaround.perMentor.length > 0 && (
        <ul className="rows" aria-label={t("turnaroundPerMentor")}>
          {turnaround.perMentor.map((m) => {
            const name = m.mentorName ?? String(m.mentorProfileId);
            const hours = hoursText(m.medianHours);
            return (
              <li key={m.mentorProfileId}>
                {hours === null
                  ? t("turnaroundMentorNone", { name })
                  : t("turnaroundMentor", { name, hours, count: m.assessments })}
              </li>
            );
          })}
        </ul>
      )}
    </section>
  );
}

type Outcome = { saved: string } | { problem: Problem };

/** Fetched with the admin's token and saved through a Blob URL, as the research export is. */
function Download({ userId, days }: { userId: number; days: ReportDays }) {
  const t = useTranslations("admin");
  const { api } = useServices();
  const [busy, setBusy] = useState(false);
  const [outcome, setOutcome] = useState<Outcome | null>(null);
  // State lags a double tap; this doesn't.
  const running = useRef(false);

  async function download() {
    if (running.current) return;
    running.current = true;
    setBusy(true);
    setOutcome(null);
    try {
      const blob = await api.download(`/api/v1/admin/ops-report.csv?days=${days}`, {
        asUser: userId,
        timeoutMs: 120_000,
      });
      const name = reportFileName(days);
      saveBlob(blob, name);
      setOutcome({ saved: name });
    } catch (e) {
      console.warn("Could not download ops-report.csv", e);
      setOutcome({ problem: problemsFrom(e)[0] });
    }
    running.current = false;
    setBusy(false);
  }

  return (
    <>
      <div className="menu">
        <button type="button" disabled={busy} onClick={() => void download()}>
          <span aria-hidden="true">📥</span> {t(busy ? "downloading" : "downloadReport")}
        </button>
      </div>
      {outcome && "saved" in outcome && (
        <p role="status">
          <span aria-hidden="true">✅</span> {t("downloaded", { file: outcome.saved })}
        </p>
      )}
      {outcome && "problem" in outcome && (
        <p role="alert">
          <span aria-hidden="true">⚠️</span> {t(`problems.${outcome.problem}`)}
        </p>
      )}
    </>
  );
}
