"use client";

import { useState } from "react";
import { TOGGLE } from "@/components/ui/Button";
import { CheckIcon, ChecklistIcon } from "@/components/ui/icons";
import { useSiteMessages } from "./useSiteMessages";

type Decision = "approve" | "needsMore" | "reject";

/**
 * Interactive read-only example checklist shown on /mentors/.
 * Clearly labelled as an example; sends zero network requests.
 */
export function MentorsChecklistSample() {
  const { s } = useSiteMessages();
  const [checked, setChecked] = useState<Record<string, boolean>>({ c1: true, c2: true, c3: false });
  const [decision, setDecision] = useState<Decision>("approve");

  const rows = [
    { id: "c1", label: s.mentors.items.c1 },
    { id: "c2", label: s.mentors.items.c2 },
    { id: "c3", label: s.mentors.items.c3 },
  ];

  return (
    <div className="overflow-hidden rounded-lg border border-line bg-surface shadow-badge">
      <div className="bg-foot px-5 py-3.5 text-on-foot">
        <div className="flex items-center justify-between gap-2">
          <p className="site-display flex items-center gap-2 text-lg font-bold">
            <ChecklistIcon className="size-5 text-helmet" />
            <span>{s.mentors.checklistTitle}</span>
          </p>
        </div>
        <p className="mt-1 text-sm text-muted">{s.mentors.taskSample}</p>
      </div>
      <div aria-hidden="true" className="ruler h-2.5 bg-helmet [--ruler-color:var(--color-site-slate)]" />

      <div className="p-5 sm:p-6">
        <p className="mb-4 text-sm text-muted">{s.mentors.checklistNote}</p>
        <ul className="divide-y divide-line border-y border-line">
          {rows.map(({ id, label }) => {
            const active = checked[id];
            return (
              <li key={id}>
                <button
                  type="button"
                  aria-pressed={active}
                  onClick={() => setChecked((prev) => ({ ...prev, [id]: !prev[id] }))}
                  className="flex min-h-12 w-full items-start gap-3 py-3.5 text-start text-ink hover:bg-ink/4"
                >
                  <span
                    className={
                      "mt-0.5 inline-flex size-6 shrink-0 items-center justify-center rounded border-2 " +
                      (active ? "border-ok bg-ok text-white" : "border-field bg-surface")
                    }
                  >
                    {active && <CheckIcon className="size-4" />}
                  </span>
                  <span className="text-base">{label}</span>
                </button>
              </li>
            );
          })}
        </ul>

        <fieldset className="mt-6">
          <legend className="text-sm font-semibold text-ink">{s.mentors.decisions.label}</legend>
          <div className="mt-2.5 flex flex-wrap gap-2.5">
            {(["approve", "needsMore", "reject"] as const).map((key) => (
              <button
                key={key}
                type="button"
                aria-pressed={decision === key}
                onClick={() => setDecision(key)}
                className={TOGGLE}
              >
                {s.mentors.decisions[key]}
              </button>
            ))}
          </div>
        </fieldset>

        <p className="mt-4 text-sm text-muted">{s.mentors.ratingExplain}</p>
      </div>
    </div>
  );
}

