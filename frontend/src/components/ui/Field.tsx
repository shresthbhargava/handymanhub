import { useId, type InputHTMLAttributes } from "react";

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
        className={
          "block min-h-12 w-full rounded-md border-2 border-field bg-surface px-3.5 py-2 text-lg text-ink " +
          "aria-invalid:border-danger"
        }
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
