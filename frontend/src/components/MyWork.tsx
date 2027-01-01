"use client";

import { useTranslations } from "next-intl";
import type { ComponentType, SVGProps } from "react";
import type { MyEvidenceDto } from "@/lib/api/types";
import type { Saved } from "@/lib/useSaved";
import { ExperimentalLabel } from "./ExperimentalLabel";
import { OfflineNote } from "./OfflineNote";
import { BanIcon, CheckCircleIcon, ClockIcon, InfoIcon, SendIcon, XCircleIcon } from "./ui/icons";
import { ROW, ROWS, Section } from "./ui/Screen";

type Icon = ComponentType<SVGProps<SVGSVGElement>>;

// Drawn, not emoji; the colour says which way it went, the words say what.
const ICONS: Record<string, { Icon: Icon; colour: string }> = {
  draft: { Icon: SendIcon, colour: "text-muted" },
  waiting: { Icon: ClockIcon, colour: "text-muted" },
  withdrawn: { Icon: BanIcon, colour: "text-muted" },
  approved: { Icon: CheckCircleIcon, colour: "text-ok" },
  needsMore: { Icon: InfoIcon, colour: "text-link" },
  rejected: { Icon: XCircleIcon, colour: "text-danger" },
};

/** Where an item stands. Approved only if every rater approved, as scoring counts it. */
function resultOf({
  status,
  outcome,
}: MyEvidenceDto): "draft" | "waiting" | "withdrawn" | "approved" | "needsMore" | "rejected" {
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

  return (
    <Section id="my-work-title" title={tHome("worker")}>
      <OfflineNote {...work} />
      {items?.length === 0 && <p className="mt-3 text-muted">{t("empty")}</p>}
      <ul className={`mt-3 ${items?.length ? ROWS : ""}`}>
        {items?.map((item) => {
          const result = resultOf(item);
          const { Icon, colour } = ICONS[result];
          const comments = result === "needsMore" || result === "rejected" ? item.outcome!.comments : [];
          return (
            <li key={item.id} className={`${ROW} grid gap-1`}>
              <strong className="font-semibold">{taskName(item.taskId)}</strong>
              <p className="flex items-start gap-2">
                <Icon className={`mt-0.5 size-5 shrink-0 ${colour}`} />
                {result === "approved"
                  ? t("approved", { rating: String(Math.round(item.outcome!.meanRating! * 10) / 10) })
                  : t(result)}
              </p>
              {result === "approved" && <ExperimentalLabel />}
              {comments.length > 0 && (
                <>
                  <p className="mt-2 text-sm font-semibold text-muted">{t("comments")}</p>
                  {comments.map((comment, i) => (
                    <blockquote key={i} className="m-0 border-s-4 border-line ps-3 whitespace-pre-wrap">
                      {comment}
                    </blockquote>
                  ))}
                </>
              )}
            </li>
          );
        })}
      </ul>
    </Section>
  );
}
