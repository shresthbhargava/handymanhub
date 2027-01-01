"use client";

import { useSearchParams } from "next/navigation";
import { useTranslations } from "next-intl";
import { Fragment, Suspense } from "react";
import { AdminScreen } from "@/components/admin/AdminScreen";
import { LoadFailed } from "@/components/admin/LoadFailed";
import { useOnline } from "@/components/admin/useOnline";
import { ExperimentalLabel } from "@/components/ExperimentalLabel";
import { Loading } from "@/components/Loading";
import { useLocale } from "@/i18n/I18nProvider";
import { ageInDays, correctedRating, decimals } from "@/lib/adminData";
import type { PilotWorker, SkillCardDto } from "@/lib/api/types";
import { Notice } from "@/components/ui/Notice";

const BACK = { href: "/admin/workers/", label: "backToWorkers" } as const;

export default function CompetencyPage() {
  return (
    <AdminScreen title="competency" back={BACK} wide>
      {(userId) => (
        // A static export knows the query string only in the browser.
        <Suspense fallback={<Loading />}>
          <Explanation userId={userId} />
        </Suspense>
      )}
    </AdminScreen>
  );
}

function Explanation({ userId }: { userId: number }) {
  const t = useTranslations("admin");
  const workerId = useSearchParams().get("workerId") ?? "";
  if (!/^\d+$/.test(workerId)) {
    return (
      <Notice tone="danger" role="alert" className="mt-4">
        {t("noWorkerChosen")}
      </Notice>
    );
  }
  // Keyed, so that one worker's numbers never show under another's name.
  return <Card key={workerId} userId={userId} workerId={workerId} />;
}

const COLUMNS = ["task", "score", "nEff", "age", "recency", "confidence", "weight", "rating"] as const;

/** The experimental score, term by term. Online only: it is another person's record. */
function Card({ userId, workerId }: { userId: number; workerId: string }) {
  const t = useTranslations("admin");
  const { locale } = useLocale();
  const card = useOnline<SkillCardDto>(userId, `/api/v1/workers/${workerId}/competency`);
  // Only for the name: the numbers don't wait for it.
  const workers = useOnline<PilotWorker[]>(userId, "/api/v1/pilot/workers");
  const worker = workers.data?.find((each) => String(each.workerListingId) === workerId);
  const name = (thing: { nameEn: string; nameHi: string }) => (locale === "hi" ? thing.nameHi : thing.nameEn);

  let body;
  if (card.data === null) body = <LoadFailed retry={card.reload} />;
  else if (!card.data) body = <Loading inline />;
  else if (card.data.trades.length === 0) body = <p className="mt-4 text-muted">{t("noScores")}</p>;
  else {
    const model = card.data.biasModel;
    // Before the first run nothing is corrected, so there are no brackets to explain.
    const modelLine =
      !model || model.runId === null ? (
        <p className="mt-4 text-sm text-muted">{t("biasModelNone")}</p>
      ) : (
        <div className="mt-4 grid gap-0.5 text-sm text-muted">
          <p>{t("biasModelRun", { version: model.version, runId: String(model.runId) })}</p>
          <p>{t("rawInBrackets")}</p>
        </div>
      );
    const trades = card.data.trades.map((trade) => (
      <section key={trade.tradeCode} aria-label={name(trade)} className="mt-8">
        <h2 className="text-lg font-bold sm:text-xl">{name(trade)}</h2>
        {/* Scrolls sideways on a phone rather than squeezing the numbers. */}
        <div className="mt-3 overflow-x-auto rounded-lg border border-line bg-surface">
          <table className="w-full min-w-[44rem] border-collapse text-start text-sm tabular-nums [&_td]:border-t [&_td]:border-line [&_td]:px-3 [&_td]:py-2.5 [&_td]:align-top">
            <thead>
              <tr className="bg-ink/5 text-muted">
                {COLUMNS.map((column) => (
                  <th key={column} scope="col" className="px-3 py-2.5 text-start font-semibold">
                    {t(`columns.${column}`)}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {trade.tasks.map((task) => {
                const terms = task.terms ?? [];
                const span = Math.max(1, terms.length);
                const head = (
                  <>
                    <td rowSpan={span} className="font-semibold">
                      {name(task)}
                    </td>
                    <td rowSpan={span}>
                      <strong className="font-display text-lg font-bold">{decimals(task.score, 3)}</strong>
                      <ExperimentalLabel className="mt-1 min-w-40" />
                    </td>
                    <td rowSpan={span}>{decimals(task.nEff, 2)}</td>
                  </>
                );
                if (terms.length === 0) {
                  return (
                    <tr key={task.code}>
                      {head}
                      <td colSpan={5} className="text-muted">
                        {t("noTerms")}
                      </td>
                    </tr>
                  );
                }
                return (
                  <Fragment key={task.code}>
                    {terms.map((term, i) => (
                      <tr key={term.evidenceId}>
                        {i === 0 && head}
                        <td>{ageInDays(term.ageDays)}</td>
                        <td>{decimals(term.recency, 3)}</td>
                        <td>{decimals(term.confidence, 3)}</td>
                        <td>{decimals(term.weight, 3)}</td>
                        <td>{correctedRating(term.rating, term.rawRating)}</td>
                      </tr>
                    ))}
                  </Fragment>
                );
              })}
            </tbody>
          </table>
        </div>
      </section>
    ));
    body = (
      <>
        {modelLine}
        {trades}
      </>
    );
  }

  return (
    <>
      {/* First, before any number on the page. */}
      <ExperimentalLabel className="mt-2" />
      <p className="mt-4 font-display text-lg font-bold">{t("forWorker", { name: worker?.name ?? workerId })}</p>
      {body}
    </>
  );
}
