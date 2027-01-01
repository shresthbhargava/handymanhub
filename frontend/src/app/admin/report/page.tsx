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
import { Loading } from "@/components/Loading";
import { Button, TOGGLE } from "@/components/ui/Button";
import { DownloadIcon } from "@/components/ui/icons";
import { Notice } from "@/components/ui/Notice";
import { ROWS } from "@/components/ui/Screen";

export default function ReportPage() {
  return (
    <AdminScreen title="report" wide>
      {(userId) => <Report userId={userId} />}
    </AdminScreen>
  );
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

const missedANight = (computedAt: string, to: string) => Date.parse(to) - Date.parse(computedAt) > STALE_AFTER_MS;

/** The coordinator's weekly report. Online only: it names mentors. */
function Report({ userId }: { userId: number }) {
  const t = useTranslations("admin");
  const [days, setDays] = useState<ReportDays>(7);
  const report = useOnline<OpsReportDto>(userId, `/api/v1/admin/ops-report?days=${days}`);
  const format = useDateTime();

  let body;
  if (report.data === null) body = <LoadFailed retry={report.reload} />;
  else if (!report.data) body = <Loading inline />;
  else {
    const r = report.data;
    body = (
      <>
        <p className="mt-6 text-sm text-muted">{t("reportWindow", { from: format(r.from), to: format(r.to) })}</p>
        <ul className="mt-3 grid border-t border-line sm:grid-cols-2 sm:gap-x-10" aria-label={t("reportFigures")}>
          {FIGURES.map((figure) => (
            <li key={figure} className="flex items-baseline justify-between gap-4 border-b border-line py-3">
              <span>{t(`figures.${figure}`)}</span>{" "}
              <strong className="font-display text-xl font-bold tabular-nums">{r[figure]}</strong>
            </li>
          ))}
        </ul>
        <p className="mt-3 text-sm text-muted">{t("nowNote")}</p>
        <div className="mt-6 grid gap-1">
          <p>{r.biasModel === "none" ? t("biasModelNone") : t("biasModel", { model: r.biasModel })}</p>
          {r.biasModelComputedAt && (
            <p className="text-sm text-muted">{t("biasModelComputedAt", { time: format(r.biasModelComputedAt) })}</p>
          )}
        </div>
        {r.biasModelComputedAt && missedANight(r.biasModelComputedAt, r.to) && (
          <Notice tone="danger" role="status" className="mt-3">
            {t("biasModelStale")}
          </Notice>
        )}
        <Turnaround turnaround={r.turnaround} />
      </>
    );
  }

  return (
    <>
      <p className="mt-2 max-w-prose text-muted">{t("reportHelp")}</p>
      <div className="mt-5 flex flex-wrap gap-2" role="group" aria-label={t("reportPeriod")}>
        {REPORT_DAYS.map((d) => (
          <button
            key={d}
            type="button"
            aria-pressed={d === days}
            onClick={() => setDays(d)}
            className={`${TOGGLE} px-4`}
          >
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
    <section aria-labelledby={id} className="mt-10 border-t border-line pt-8">
      <h2 id={id} className="text-lg font-bold sm:text-xl">
        {t("turnaround")}
      </h2>
      <p className="mt-2 max-w-prose text-muted">{t("turnaroundHelp")}</p>
      <p className="mt-3 font-semibold">
        {overall === null
          ? t("turnaroundNone")
          : t("turnaroundOverall", { hours: overall, count: turnaround.assessments })}
      </p>
      {turnaround.perMentor.length > 0 && (
        <ul className={`mt-3 ${ROWS}`} aria-label={t("turnaroundPerMentor")}>
          {turnaround.perMentor.map((m) => {
            const name = m.mentorName ?? String(m.mentorProfileId);
            const hours = hoursText(m.medianHours);
            return (
              <li key={m.mentorProfileId} className="py-2.5">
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
      <div className="mt-10 border-t border-line pt-6">
        <Button variant="secondary" disabled={busy} onClick={() => void download()}>
          <DownloadIcon className="size-5 shrink-0" />
          {t(busy ? "downloading" : "downloadReport")}
        </Button>
      </div>
      {outcome && "saved" in outcome && (
        <Notice tone="ok" role="status" className="mt-3">
          {t("downloaded", { file: outcome.saved })}
        </Notice>
      )}
      {outcome && "problem" in outcome && (
        <Notice tone="danger" role="alert" className="mt-3">
          {t(`problems.${outcome.problem}`)}
        </Notice>
      )}
    </>
  );
}
