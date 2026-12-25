"use client";

import { useTranslations } from "next-intl";
import { useId, type InputHTMLAttributes, type ReactNode } from "react";
import type { Problem } from "@/lib/onboarding";

export function Alerts({ problems }: { problems: Problem[] }) {
  const t = useTranslations("admin.problems");
  return problems.map((problem) => (
    <p key={problem} role="alert">
      <span aria-hidden="true">⚠️</span> {t(problem)}
    </p>
  ));
}

/** The problems that belong under this control. */
export const only = (problems: Problem[], ...mine: Problem[]) => problems.filter((p) => mine.includes(p));

type SelectProps = {
  label: string;
  value: string;
  onChange: (value: string) => void;
  problems?: Problem[];
  children: ReactNode;
};

// Labels are tied by id: a label around a <select> would take in its options' text.
export function Select({ label, value, onChange, problems = [], children }: SelectProps) {
  const id = useId();
  return (
    <div className="field">
      <label htmlFor={id}>{label}</label>
      <select id={id} value={value} onChange={(e) => onChange(e.target.value)} aria-invalid={problems.length > 0}>
        {children}
      </select>
      <Alerts problems={problems} />
    </div>
  );
}

type InputProps = InputHTMLAttributes<HTMLInputElement> & { label: string; problems?: Problem[] };

export function Input({ label, problems = [], ...input }: InputProps) {
  const id = useId();
  return (
    <div className="field">
      <label htmlFor={id}>{label}</label>
      {/* autoComplete off: these are other people's details, and their PINs. */}
      <input id={id} type="text" autoComplete="off" aria-invalid={problems.length > 0} {...input} />
      <Alerts problems={problems} />
    </div>
  );
}
