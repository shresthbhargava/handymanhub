"use client";

import { useTranslations } from "next-intl";
import { useAccountMessages } from "@/components/account/useAccountMessages";
import { useId, type ReactNode } from "react";
import { LoadFailed } from "@/components/admin/LoadFailed";
import { useOnline } from "@/components/admin/useOnline";
import { AppHeader } from "@/components/AppHeader";
import { Loading } from "@/components/Loading";
import { buttonClass } from "@/components/ui/Button";
import {
  AlertIcon,
  BookIcon,
  ChartIcon,
  ChecklistIcon,
  ChevronDownIcon,
  ClockIcon,
  DownloadIcon,
  HelmetIcon,
  PlusIcon,
  StarIcon,
  ToolboxIcon,
} from "@/components/ui/icons";
import { Badge } from "@/components/ui/Notice";
import { NavRow, ROW, ROWS, Screen, Title } from "@/components/ui/Screen";
import { RequireRole } from "@/components/RequireRole";
import { useRatingsLink } from "@/components/ratings/useRatingsLink";
import { marketplaceEnabled } from "@/lib/marketplaceEnabled";
import { mentorName, overdueFirst, RUNBOOK_COLLUSION, RUNBOOK_UNASSIGNED } from "@/lib/adminData";
import type { AssessmentBacklogDto, CollusionReportRow, MentorSummary } from "@/lib/api/types";
import { useStoredSession } from "@/lib/services";
import { useDateTime } from "@/lib/useDateTime";

const SCREENS = [
  { href: "/admin/onboard/", Icon: PlusIcon, label: "onboard" },
  { href: "/admin/workers/", Icon: HelmetIcon, label: "workers" },
  { href: "/admin/catalogue/", Icon: ToolboxIcon, label: "catalogue" },
  { href: "/admin/test-lists/", Icon: ChecklistIcon, label: "testLists" },
  { href: "/admin/export/", Icon: DownloadIcon, label: "export" },
  { href: "/admin/report/", Icon: ChartIcon, label: "report" },
] as const;

export default function AdminPage() {
  const t = useTranslations("admin");
  const tHome = useTranslations("home");
  const session = useStoredSession();
  const ratingsLink = useRatingsLink();
  const { m } = useAccountMessages();
  return (
    <RequireRole role="ADMIN">
      <AppHeader />
      <Screen word="admin" wide>
        <Title>{tHome("admin")}</Title>
        <nav className="mt-6">
          {/* Rows in columns, not a grid of cards: a menu. */}
          <ul className="grid border-t border-line sm:grid-cols-2 sm:gap-x-10 lg:grid-cols-3">
            {SCREENS.map(({ href, Icon, label }) => (
              <li key={href} className="border-b border-line">
                <NavRow href={href} Icon={Icon}>
                  {t(label)}
                </NavRow>
              </li>
            ))}
            {marketplaceEnabled() && (
              <li className="border-b border-line">
                <NavRow href="/admin/reviews/" Icon={StarIcon}>
                  {ratingsLink.adminHome}
                </NavRow>
              </li>
            )}
            {marketplaceEnabled() && (
              <li className="border-b border-line">
                <NavRow href="/admin/problems/" Icon={AlertIcon}>
                  {m.admin.link}
                </NavRow>
              </li>
            )}
          </ul>
        </nav>
        {session ? (
          <>
            <Backlog userId={session.userId} />
            <Collusion userId={session.userId} />
          </>
        ) : (
          <Loading inline />
        )}
      </Screen>
    </RequireRole>
  );
}

/** What the coordinator has to chase. Online only: it names other people's work. */
function Backlog({ userId }: { userId: number }) {
  const t = useTranslations("admin");
  const backlog = useOnline<AssessmentBacklogDto>(userId, "/api/v1/admin/assessment-backlog");
  const mentors = useOnline<MentorSummary[]>(userId, "/api/v1/admin/mentors");
  const format = useDateTime();

  let body: ReactNode;
  if (backlog.data === null) body = <LoadFailed retry={backlog.reload} />;
  else if (mentors.data === null) body = <LoadFailed retry={mentors.reload} />;
  else if (!backlog.data || !mentors.data) body = <Loading inline />;
  else {
    const { open, singleRater, unassigned } = backlog.data;
    const names = mentors.data;
    body = (
      <div className="mt-4 grid gap-x-12 gap-y-8 lg:grid-cols-[minmax(0,3fr)_minmax(0,2fr)]">
        <Section title={t("openSection")} count={open.length}>
          {overdueFirst(open).map((item) => (
            <li
              key={`${item.evidenceId}:${item.mentorProfileId}`}
              className={`grid gap-0.5 py-3 ${item.overdue ? "border-s-4 border-s-danger ps-3" : ""}`}
            >
              {item.overdue && (
                <span className="mb-1">
                  <Badge tone="danger">
                    <ClockIcon className="size-4 shrink-0" />
                    {t("overdue")}
                  </Badge>
                </span>
              )}
              <p className="font-semibold wrap-anywhere">{t("evidenceId", { id: item.evidenceId })}</p>
              <p className="text-sm text-muted">{t(`reasons.${item.reason}`)}</p>
              <p>{t("assignedTo", { name: mentorName(names, item.mentorProfileId) })}</p>
              <p className="text-sm text-muted">{t("due", { time: format(item.dueAt) })}</p>
            </li>
          ))}
        </Section>
        <div className="grid content-start gap-8">
          <Section title={t("singleRater")} count={singleRater.length}>
            {singleRater.map((id) => (
              <li key={id} className="py-3">
                <p className="wrap-anywhere">{t("evidenceId", { id })}</p>
              </li>
            ))}
          </Section>
          {/* Work nobody can assess: drawn in red, with what to do about it. */}
          <Section
            title={t("unassigned")}
            count={unassigned.length}
            className={unassigned.length > 0 ? "rounded-lg border-2 border-danger p-4 [&_h3]:text-danger" : undefined}
            footer={
              <a
                href={RUNBOOK_UNASSIGNED}
                className={`${buttonClass(unassigned.length > 0 ? "danger" : "secondary")} mt-4`}
                target="_blank"
                rel="noopener noreferrer"
              >
                <BookIcon className="size-5 shrink-0" />
                {t("unassignedHelp")}
              </a>
            }
          >
            {unassigned.map((id) => (
              <li key={id} className="py-3">
                <p className="wrap-anywhere">{t("evidenceId", { id })}</p>
              </li>
            ))}
          </Section>
        </div>
      </div>
    );
  }

  return (
    <>
      <h2 className="mt-12 text-lg font-bold sm:text-xl">{t("backlog")}</h2>
      {body}
    </>
  );
}

/**
 * Mentor–worker pairs whose ratings ran above the other mentors' (spec 4.6). Report
 * only: a prompt to look, not a finding. Online only: it names workers.
 * Closed until tapped: this screen is open while people are onboarded in person,
 * so the names are not on it at a glance.
 */
function Collusion({ userId }: { userId: number }) {
  const t = useTranslations("admin");
  const report = useOnline<CollusionReportRow[]>(userId, "/api/v1/admin/collusion-report");

  let body: ReactNode;
  if (report.data === null) body = <LoadFailed retry={report.reload} />;
  else if (!report.data) body = <Loading inline />;
  else
    body = (
      <details className="group rounded-lg border border-line bg-surface">
        {/* The title and count only: the names are inside. */}
        <summary
          className={
            "flex min-h-14 cursor-pointer list-none items-center gap-3 px-4 py-3 font-display text-lg font-bold " +
            "[&::-webkit-details-marker]:hidden"
          }
        >
          <ChevronDownIcon className="size-5 shrink-0 -rotate-90 group-open:rotate-0" />
          {t("collusionSummary", { count: report.data.length })}
        </summary>
        <div className="border-t border-line px-4 pt-3 pb-4">
          <p className="max-w-prose text-muted">{t("collusionHelp")}</p>
          {report.data.length === 0 ? (
            <p className="mt-3">{t("collusionNone")}</p>
          ) : (
            <ul className={`mt-3 ${ROWS}`}>
              {report.data.map((row) => (
                <li key={`${row.mentorProfileId}:${row.workerProfileId}`} className={`${ROW} grid gap-1`}>
                  <p className="font-semibold">
                    {t("collusionPair", {
                      mentor: row.mentorName ?? String(row.mentorProfileId),
                      worker: row.workerName ?? String(row.workerProfileId),
                    })}
                  </p>
                  {/* The server's 4 places: rounded to 2, a pair just over 1 would read as 1.00. */}
                  <p className="text-sm text-muted tabular-nums">
                    {t("collusionDetail", { items: row.items, excess: row.meanExcess.toFixed(4) })}
                  </p>
                </li>
              ))}
            </ul>
          )}
          <a
            href={RUNBOOK_COLLUSION}
            className={`${buttonClass("secondary")} mt-4`}
            target="_blank"
            rel="noopener noreferrer"
          >
            <BookIcon className="size-5 shrink-0" />
            {t("collusionRunbook")}
          </a>
        </div>
      </details>
    );

  return (
    <section aria-label={t("collusionTitle")} className="mt-12">
      {body}
    </section>
  );
}

function Section(props: { title: string; count: number; className?: string; footer?: ReactNode; children: ReactNode }) {
  const t = useTranslations("admin");
  const id = useId();
  return (
    <section aria-labelledby={id} className={props.className}>
      {/* The count beside the heading, not in it: the heading names the list. */}
      <div className="flex items-center gap-2">
        <h3 id={id} className="text-lg">
          {props.title}
        </h3>
        <span className="rounded-full bg-ink/8 px-2.5 font-semibold tabular-nums">{props.count}</span>
      </div>
      {props.count === 0 ? (
        <p className="mt-2 text-muted">{t("none")}</p>
      ) : (
        <ul className={`mt-2 ${ROWS}`}>{props.children}</ul>
      )}
      {props.footer}
    </section>
  );
}
