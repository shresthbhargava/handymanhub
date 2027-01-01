import type { ButtonHTMLAttributes } from "react";

export type ButtonVariant = "primary" | "secondary" | "quiet";

// Every variant is at least 48 px high (min-h-12) with text no smaller than the body's.
const BASE =
  "inline-flex min-h-12 items-center justify-center gap-2 rounded-md px-5 py-2 text-center text-base font-semibold no-underline " +
  "disabled:cursor-not-allowed disabled:opacity-55 aria-disabled:cursor-not-allowed aria-disabled:opacity-55";

const VARIANTS: Record<ButtonVariant, string> = {
  // The one bold colour: the action the screen is for.
  primary: "border-2 border-on-accent/15 bg-accent text-on-accent hover:brightness-95 active:brightness-90",
  secondary: "border-2 border-ink bg-transparent text-ink hover:bg-ink/5 active:bg-ink/10",
  quiet: "border-2 border-transparent bg-transparent text-link underline underline-offset-4 hover:bg-link/8",
};

/** The classes of a button, for a link that looks like one. */
export function buttonClass(variant: ButtonVariant): string {
  return `${BASE} ${VARIANTS[variant]}`;
}

type ButtonProps = ButtonHTMLAttributes<HTMLButtonElement> & { variant: ButtonVariant };

/** A button that does nothing to a form unless it says type="submit". */
export function Button({ variant, className, type = "button", ...props }: ButtonProps) {
  return (
    <button
      type={type}
      className={className ? `${buttonClass(variant)} ${className}` : buttonClass(variant)}
      {...props}
    />
  );
}
