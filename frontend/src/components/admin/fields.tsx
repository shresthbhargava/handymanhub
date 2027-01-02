"use client";

import { useTranslations } from "next-intl";
import { useId, type InputHTMLAttributes, type ReactNode } from "react";
import { INPUT } from "@/components/ui/Field";
import { Notice } from "@/components/ui/Notice";
import type { Problem } from "@/lib/onboarding";

export function Alerts({ problems }: { problems: Problem[] }) {
  const t = useTranslations("admin.problems");
  return problems.map((problem) => (
    <Notice key={problem} tone="danger" role="alert">
      {t(problem)}
    </Notice>
  ));
}

/** A labelled control with its problems under it. */
export const FIELD = "grid gap-1.5";
export const LABEL = "font-semibold";
/** A form of labelled fields, one under another, at a readable width. */
export const FORM = "grid max-w-xl gap-5";
/** A fieldset that only groups, drawing nothing. */
export const PLAIN_FIELDSET = "m-0 min-w-0 border-0 p-0";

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
    <div className={FIELD}>
      <label htmlFor={id} className={LABEL}>
        {label}
      </label>
      <select
        id={id}
        value={value}
        onChange={(e) => onChange(e.target.value)}
        aria-invalid={problems.length > 0}
        className={INPUT}
      >
        {children}
      </select>
      <Alerts problems={problems} />
    </div>
  );
}

type InputProps = InputHTMLAttributes<HTMLInputElement> & { label: string; hint?: string; problems?: Problem[] };

export function Input({ label, hint, problems = [], ...input }: InputProps) {
  const id = useId();
  return (
    <div className={FIELD}>
      <label htmlFor={id} className={LABEL}>
        {label}
      </label>
      {/* autoComplete off: these are other people's details, and their PINs. */}
      <input
        id={id}
        type="text"
        autoComplete="off"
        aria-invalid={problems.length > 0}
        aria-describedby={hint ? `${id}-hint` : undefined}
        className={INPUT}
        {...input}
      />
      {hint && (
        <p id={`${id}-hint`} className="text-sm text-muted">
          {hint}
        </p>
      )}
      <Alerts problems={problems} />
    </div>
  );
}
