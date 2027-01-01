import type { ButtonHTMLAttributes } from "react";

export type ButtonVariant = "primary" | "secondary" | "quiet" | "danger";

// Every variant is at least 48 px high (min-h-12) with text no smaller than the body's.
// No padding here: it comes from the size, so that a class passed in never has to beat it.
const BASE =
  "inline-flex min-h-12 items-center justify-center gap-2 rounded-md py-2 text-center text-base font-semibold no-underline " +
  "disabled:cursor-not-allowed disabled:opacity-55 aria-disabled:cursor-not-allowed aria-disabled:opacity-55";

const VARIANTS: Record<ButtonVariant, string> = {
  // The one bold colour, terracotta: the action the screen is for. Darker, never
  // lighter, on hover, so the white text keeps its contrast.
  primary: "border-2 border-transparent bg-accent text-on-accent hover:brightness-90 active:brightness-80",
  // The site's outlined button: a soft cotton frame that turns brass.
  secondary:
    "border-2 border-ink/50 bg-page/40 text-ink hover:border-helmet hover:text-link active:bg-ink/10",
  quiet: "border-2 border-transparent bg-transparent text-link underline underline-offset-4 hover:bg-link/8",
  // What can't be undone: withdrawing, deleting, making a passport not current.
  danger: "border-2 border-danger bg-transparent text-danger hover:bg-danger/8 active:bg-danger/12",
};

/** `compact` for a bar or a row with little room: the header, beside a heading. */
export type ButtonSize = "default" | "compact";

const SIZES: Record<ButtonSize, string> = { default: "px-5", compact: "px-3" };

const classesOf = (variant: ButtonVariant, size: ButtonSize) => `${BASE} ${SIZES[size]} ${VARIANTS[variant]}`;

/** The classes of a button, for a link that looks like one. */
export function buttonClass(variant: ButtonVariant): string {
  return classesOf(variant, "default");
}

/** The same, with less room at the sides. */
export function compactButtonClass(variant: ButtonVariant): string {
  return classesOf(variant, "compact");
}

type ButtonProps = ButtonHTMLAttributes<HTMLButtonElement> & { variant: ButtonVariant; size?: ButtonSize };

/** A button that does nothing to a form unless it says type="submit". */
export function Button({ variant, size = "default", className, type = "button", ...props }: ButtonProps) {
  const classes = classesOf(variant, size);
  return <button type={type} className={className ? `${classes} ${className}` : classes} {...props} />;
}

/**
 * One of a set of choices that stays pressed (aria-pressed): a decision, a score.
 * Pressed is drawn as ink on the page's colour, not by colour alone.
 */
export const TOGGLE =
  "inline-flex min-h-12 min-w-12 items-center justify-center gap-2 rounded-md border-2 border-field bg-surface px-2 py-2 " +
  "text-center font-semibold text-ink hover:border-helmet disabled:cursor-not-allowed disabled:opacity-55 " +
  "aria-pressed:border-ink aria-pressed:bg-ink aria-pressed:text-page";
