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

const BACK = { href: "/admin/workers/", label: "backToWorkers" } as const;

export default function CompetencyPage() {
  return (
    <AdminScreen title="competency" back={BACK}>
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
      <p role="alert">
        <span aria-hidden="true">⚠️</span> {t("noWorkerChosen")}
      </p>
    );
  }
  // Keyed, so that one worker's numbers never show under another's name.
  return <Card key={workerId} userId={userId} workerId={workerId} />;
}

const COLUMNS = ["task", "score", "nEff", "age", "recency", "confidence", "weight", "rating"] as const;

/** The experimental score, term by term. Online only: it is another person's record. */
function Card({ userId, workerId }: { userId: number; workerId: string }) {
  const t = useTranslations("admin");
  const tCommon = useTranslations("common");
  const { locale } = useLocale();
  const card = useOnline<SkillCardDto>(userId, `/api/v1/workers/${workerId}/competency`);
  // Only for the name: the numbers don't wait for it.
  const workers = useOnline<PilotWorker[]>(userId, "/api/v1/pilot/workers");
  const worker = workers.data?.find((each) => String(each.workerListingId) === workerId);
  const name = (thing: { nameEn: string; nameHi: string }) => (locale === "hi" ? thing.nameHi : thing.nameEn);

  let body;
  if (card.data === null) body = <LoadFailed retry={card.reload} />;
  else if (!card.data) body = <p role="status">{tCommon("loading")}</p>;
  else if (card.data.trades.length === 0) body = <p>{t("noScores")}</p>;
  else {
    const model = card.data.biasModel;
    // Before the first run nothing is corrected, so there are no brackets to explain.
    const modelLine =
      !model || model.runId === null ? (
        <p>{t("biasModelNone")}</p>
      ) : (
        <>
          <p>{t("biasModelRun", { version: model.version, runId: String(model.runId) })}</p>
          <p>{t("rawInBrackets")}</p>
        </>
      );
    const trades = card.data.trades.map((trade) => (
      <section key={trade.tradeCode} aria-label={name(trade)}>
        <h2>{name(trade)}</h2>
        <div className="table-scroll">
          <table className="terms">
            <thead>
              <tr>
                {COLUMNS.map((column) => (
                  <th key={column} scope="col">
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
                    <td rowSpan={span}>{name(task)}</td>
                    <td rowSpan={span}>
                      <strong>{decimals(task.score, 3)}</strong>
                      <ExperimentalLabel />
                    </td>
                    <td rowSpan={span}>{decimals(task.nEff, 2)}</td>
                  </>
                );
                if (terms.length === 0) {
                  return (
                    <tr key={task.code}>
                      {head}
                      <td colSpan={5}>{t("noTerms")}</td>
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
      <ExperimentalLabel />
      <p>{t("forWorker", { name: worker?.name ?? workerId })}</p>
      {body}
    </>
  );
}
