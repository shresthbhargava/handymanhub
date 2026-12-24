"use client";

import { useTranslations } from "next-intl";
import { useState } from "react";
import { AdminScreen } from "@/components/admin/AdminScreen";
import { StaffForm } from "@/components/admin/StaffForm";
import { WorkerForm } from "@/components/admin/WorkerForm";

const TABS = [
  { id: "worker", icon: "👷" },
  { id: "mentor", icon: "🧑‍🏫" },
  { id: "assessor", icon: "📝" },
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
      <div role="tablist" className="tabs">
        {TABS.map(({ id, icon }) => (
          <button key={id} type="button" role="tab" aria-selected={tab === id} disabled={sending} onClick={() => setTab(id)}>
            <span aria-hidden="true">{icon}</span> {t(id)}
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
