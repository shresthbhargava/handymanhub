"use client";

import { useTranslations } from "next-intl";
import type { MyEvidenceDto } from "@/lib/api/types";
import type { Saved } from "@/lib/useSaved";
import { ExperimentalLabel } from "./ExperimentalLabel";
import { OfflineNote } from "./OfflineNote";

const ICONS = {
  draft: "📤",
  waiting: "⏳",
  withdrawn: "🚫",
  approved: "✅",
  needsMore: "✋",
  rejected: "❌",
};

/** Where an item stands. Approved only if every rater approved, as scoring counts it. */
function resultOf({ status, outcome }: MyEvidenceDto): keyof typeof ICONS {
  if (status === "WITHDRAWN") return "withdrawn";
  if (status === "DRAFT") return "draft";
  // Settled by time, with nobody having looked at it, is still waiting.
  if (!outcome || outcome.decisions.length === 0) return "waiting";
  if (outcome.decisions.includes("REJECTED")) return "rejected";
  if (outcome.decisions.includes("NEEDS_MORE")) return "needsMore";
  return "approved";
}

type Props = { work: Saved<MyEvidenceDto[]>; taskName: (taskId: number) => string };

/** The worker's evidence and what the mentors said, newest first (the server's order). */
export function MyWork({ work, taskName }: Props) {
  const t = useTranslations("results");
  const tHome = useTranslations("home");
  const items = work.data;
  const rated = items?.some((item) => resultOf(item) === "approved");

  return (
    <section aria-labelledby="my-work-title">
      <h2 id="my-work-title">{tHome("worker")}</h2>
      <OfflineNote {...work} />
      {items?.length === 0 && <p>{t("empty")}</p>}
      <ul className="rows">
        {items?.map((item) => {
          const result = resultOf(item);
          const comments = result === "needsMore" || result === "rejected" ? item.outcome!.comments : [];
          return (
            <li key={item.id}>
              <strong>{taskName(item.taskId)}</strong>
              <p>
                <span aria-hidden="true">{ICONS[result]}</span>{" "}
                {result === "approved"
                  ? t("approved", { rating: String(Math.round(item.outcome!.meanRating! * 10) / 10) })
                  : t(result)}
              </p>
              {comments.length > 0 && (
                <>
                  <p>{t("comments")}</p>
                  {comments.map((comment, i) => (
                    <blockquote key={i}>{comment}</blockquote>
                  ))}
                </>
              )}
            </li>
          );
        })}
      </ul>
      {rated && <ExperimentalLabel />}
    </section>
  );
}
