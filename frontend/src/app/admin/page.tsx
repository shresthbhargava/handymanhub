"use client";

import Link from "next/link";
import { useTranslations } from "next-intl";
import { useId, type ReactNode } from "react";
import { LoadFailed } from "@/components/admin/LoadFailed";
import { useOnline } from "@/components/admin/useOnline";
import { AppHeader } from "@/components/AppHeader";
import { Loading } from "@/components/Loading";
import { RequireRole } from "@/components/RequireRole";
import { mentorName, overdueFirst, RUNBOOK_COLLUSION, RUNBOOK_UNASSIGNED } from "@/lib/adminData";
import type { AssessmentBacklogDto, CollusionReportRow, MentorSummary } from "@/lib/api/types";
import { useStoredSession } from "@/lib/services";
import { useDateTime } from "@/lib/useDateTime";

const SCREENS = [
  { href: "/admin/onboard/", icon: "➕", label: "onboard" },
  { href: "/admin/workers/", icon: "👷", label: "workers" },
  { href: "/admin/catalogue/", icon: "🧰", label: "catalogue" },
  { href: "/admin/test-lists/", icon: "📋", label: "testLists" },
  { href: "/admin/export/", icon: "📤", label: "export" },
  { href: "/admin/report/", icon: "📈", label: "report" },
] as const;

export default function AdminPage() {
  const t = useTranslations("admin");
  const tHome = useTranslations("home");
  const session = useStoredSession();
  return (
    <RequireRole role="ADMIN">
      <AppHeader />
      <main>
        <h1>{tHome("admin")}</h1>
        <nav className="menu">
          {SCREENS.map(({ href, icon, label }) => (
            <Link key={href} href={href} className="button">
              <span aria-hidden="true">{icon}</span> {t(label)}
            </Link>
          ))}
        </nav>
        {session ? (
          <>
            <Backlog userId={session.userId} />
            <Collusion userId={session.userId} />
          </>
        ) : (
          <Loading />
        )}
      </main>
    </RequireRole>
  );
}

/** What the coordinator has to chase. Online only: it names other people's work. */
function Backlog({ userId }: { userId: number }) {
  const t = useTranslations("admin");
  const tCommon = useTranslations("common");
  const backlog = useOnline<AssessmentBacklogDto>(userId, "/api/v1/admin/assessment-backlog");
  const mentors = useOnline<MentorSummary[]>(userId, "/api/v1/admin/mentors");
  const format = useDateTime();

  let body: ReactNode;
  if (backlog.data === null) body = <LoadFailed retry={backlog.reload} />;
  else if (mentors.data === null) body = <LoadFailed retry={mentors.reload} />;
  else if (!backlog.data || !mentors.data) body = <p role="status">{tCommon("loading")}</p>;
  else {
    const { open, singleRater, unassigned } = backlog.data;
    const names = mentors.data;
    body = (
      <>
        <Section title={t("openSection")} count={open.length}>
          {overdueFirst(open).map((item) => (
            <li key={`${item.evidenceId}:${item.mentorProfileId}`} className={item.overdue ? "overdue" : undefined}>
              {item.overdue && (
                <span className="badge overdue">
                  <span aria-hidden="true">⏰</span> {t("overdue")}
                </span>
              )}
              <p className="id">{t("evidenceId", { id: item.evidenceId })}</p>
              <p>{t(`reasons.${item.reason}`)}</p>
              <p>{t("assignedTo", { name: mentorName(names, item.mentorProfileId) })}</p>
              <p>{t("due", { time: format(item.dueAt) })}</p>
            </li>
          ))}
        </Section>
        <Section title={t("singleRater")} count={singleRater.length}>
          {singleRater.map((id) => (
            <li key={id}>
              <p className="id">{t("evidenceId", { id })}</p>
            </li>
          ))}
        </Section>
        <Section
          title={t("unassigned")}
          count={unassigned.length}
          className="danger unassigned"
          footer={
            <a href={RUNBOOK_UNASSIGNED} className="button" target="_blank" rel="noopener noreferrer">
              <span aria-hidden="true">📖</span> {t("unassignedHelp")}
            </a>
          }
        >
          {unassigned.map((id) => (
            <li key={id}>
              <p className="id">{t("evidenceId", { id })}</p>
            </li>
          ))}
        </Section>
      </>
    );
  }

  return (
    <>
      <h2>{t("backlog")}</h2>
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
  const tCommon = useTranslations("common");
  const report = useOnline<CollusionReportRow[]>(userId, "/api/v1/admin/collusion-report");

  let body: ReactNode;
  if (report.data === null) body = <LoadFailed retry={report.reload} />;
  else if (!report.data) body = <p role="status">{tCommon("loading")}</p>;
  else
    body = (
      <details>
        <summary>{t("collusionSummary", { count: report.data.length })}</summary>
        <p>{t("collusionHelp")}</p>
        {report.data.length === 0 ? (
          <p>{t("collusionNone")}</p>
        ) : (
          <ul className="rows">
            {report.data.map((row) => (
              <li key={`${row.mentorProfileId}:${row.workerProfileId}`}>
                <p>
                  {t("collusionPair", {
                    mentor: row.mentorName ?? String(row.mentorProfileId),
                    worker: row.workerName ?? String(row.workerProfileId),
                  })}
                </p>
                {/* The server's 4 places: rounded to 2, a pair just over 1 would read as 1.00. */}
                <p>{t("collusionDetail", { items: row.items, excess: row.meanExcess.toFixed(4) })}</p>
              </li>
            ))}
          </ul>
        )}
        <a href={RUNBOOK_COLLUSION} className="button" target="_blank" rel="noopener noreferrer">
          <span aria-hidden="true">📖</span> {t("collusionRunbook")}
        </a>
      </details>
    );

  return (
    <section aria-label={t("collusionTitle")}>
      {body}
    </section>
  );
}

function Section(props: { title: string; count: number; className?: string; footer?: ReactNode; children: ReactNode }) {
  const t = useTranslations("admin");
  const id = useId();
  return (
    <section aria-labelledby={id} className={props.className}>
      <h3 id={id}>{props.title}</h3>
      {props.count === 0 ? <p>{t("none")}</p> : <ul className="rows">{props.children}</ul>}
      {props.footer}
    </section>
  );
}
