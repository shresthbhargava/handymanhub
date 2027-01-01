"use client";

import { useTranslations } from "next-intl";
import { useState } from "react";
import { AdminScreen } from "@/components/admin/AdminScreen";
import { StaffForm } from "@/components/admin/StaffForm";
import { WorkerForm } from "@/components/admin/WorkerForm";
import { ChecklistIcon, HelmetIcon, PencilIcon } from "@/components/ui/icons";

const TABS = [
  { id: "worker", Icon: HelmetIcon },
  { id: "mentor", Icon: ChecklistIcon },
  { id: "assessor", Icon: PencilIcon },
] as const;

export default function OnboardPage() {
  return <AdminScreen title="onboard">{(userId) => <Onboard userId={userId} />}</AdminScreen>;
}

function Onboard({ userId }: { userId: number }) {
  const t = useTranslations("admin.tabs");
  const [tab, setTab] = useState<(typeof TABS)[number]["id"]>("worker");
  // Leaving a form while it is being sent would lose its answer.
  const [sending, setSending] = useState(false);
  return (
    <>
      <div role="tablist" className="mt-6 mb-6 grid max-w-xl grid-cols-3 gap-1 rounded-md border-2 border-ink p-1">
        {TABS.map(({ id, Icon }) => (
          <button
            key={id}
            type="button"
            role="tab"
            aria-selected={tab === id}
            disabled={sending}
            onClick={() => setTab(id)}
            className={
              "inline-flex min-h-12 items-center justify-center gap-2 rounded-sm px-2 py-1.5 font-semibold text-ink " +
              "hover:bg-ink/6 disabled:cursor-not-allowed disabled:opacity-55 " +
              "aria-selected:bg-ink aria-selected:text-page aria-selected:hover:bg-ink"
            }
          >
            <Icon className="size-5 shrink-0 max-sm:hidden" />
            {t(id)}
          </button>
        ))}
      </div>
      {tab === "worker" ? (
        <WorkerForm userId={userId} onSending={setSending} />
      ) : (
        <StaffForm key={tab} userId={userId} role={tab} onSending={setSending} />
      )}
    </>
  );
}
