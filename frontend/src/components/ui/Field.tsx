import { useId, type InputHTMLAttributes, type ReactNode } from "react";

/** The frame of every text box, select and text area: 48 px high at least, a 3:1 border. */
export const INPUT =
  "block min-h-12 w-full rounded-md border-2 border-field bg-surface px-3.5 py-2 text-lg text-ink " +
  "placeholder:text-muted hover:border-ink/70 focus:border-helmet aria-invalid:border-danger disabled:opacity-60";

/** A checkbox or radio button with its label: the whole row is the tap target. */
export const CHOICE =
  "flex min-h-12 cursor-pointer items-center gap-3 py-1.5 has-disabled:cursor-not-allowed has-disabled:opacity-60";
export const CHOICE_INPUT = "size-6 shrink-0 accent-accent";

/** A checkbox or radio button and its label. */
export function Choice({
  children,
  className,
  ...input
}: InputHTMLAttributes<HTMLInputElement> & { children: ReactNode }) {
  return (
    <label className={className ? `${CHOICE} ${className}` : CHOICE}>
      <input className={CHOICE_INPUT} {...input} />
      <span className="min-w-0 flex-1">{children}</span>
    </label>
  );
}

type FieldProps = InputHTMLAttributes<HTMLInputElement> & {
  label: string;
  hint?: string;
  error?: string;
};

/** A labelled input, with its hint and error read out with it. */
export function Field({ label, hint, error, className, ...input }: FieldProps) {
  const id = useId();
  const hintId = hint ? `${id}-hint` : null;
  const errorId = error ? `${id}-error` : null;
  const describedBy = [hintId, errorId].filter(Boolean).join(" ") || undefined;

  return (
    <div className={className ? `grid gap-1.5 ${className}` : "grid gap-1.5"}>
      <label htmlFor={id} className="text-base font-semibold">
        {label}
      </label>
      <input
        id={id}
        aria-describedby={describedBy}
        aria-invalid={error ? true : undefined}
        className={INPUT}
        {...input}
      />
      {hint && (
        <p id={hintId!} className="text-sm text-muted">
          {hint}
        </p>
      )}
      {error && (
        <p id={errorId!} className="text-sm font-semibold text-danger">
          {error}
        </p>
      )}
    </div>
  );
}
