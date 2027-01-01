import type { ComponentType, HTMLAttributes, ReactNode, SVGProps } from "react";
import { AlertIcon, CheckCircleIcon, ClockIcon, InfoIcon, OfflineIcon } from "./icons";

export type Tone = "danger" | "ok" | "offline" | "info" | "waiting";

// A rule down the start edge and an icon: quiet, no washes. The text stays ink
// (or danger red for an alert), so it reads at AA on either theme.
const TONES: Record<Tone, { box: string; icon: string; Icon: ComponentType<SVGProps<SVGSVGElement>> }> = {
  danger: { box: "border-danger font-semibold text-danger", icon: "text-danger", Icon: AlertIcon },
  ok: { box: "border-ok text-ink", icon: "text-ok", Icon: CheckCircleIcon },
  offline: { box: "border-field text-ink", icon: "text-muted", Icon: OfflineIcon },
  // Info is neutral, so that brass means only waiting and terracotta only the main action.
  info: { box: "border-muted text-ink", icon: "text-ink", Icon: InfoIcon },
  waiting: { box: "border-pending text-ink", icon: "text-pending", Icon: ClockIcon },
};

type NoticeProps = HTMLAttributes<HTMLParagraphElement> & {
  tone: Tone;
  /** Another icon than the tone's own. */
  Icon?: ComponentType<SVGProps<SVGSVGElement>>;
  children: ReactNode;
};

/**
 * A line the user should see: a refusal, no network, something done. Its role
 * (alert, status) is the caller's to give, as each screen already decides it.
 */
export function Notice({ tone, Icon, className, children, ...props }: NoticeProps) {
  const style = TONES[tone];
  const Shown = Icon ?? style.Icon;
  return (
    // A hanging indent rather than flex: the text stays the paragraph's own, and
    // a second line starts under the first word, not under the icon.
    <p className={`border-s-4 py-1 ps-10 -indent-7 ${style.box} ${className ?? ""}`.trim()} {...props}>
      <Shown className={`me-2 inline-block size-5 align-[-0.25em] ${style.icon}`} />
      {children}
    </p>
  );
}

export type BadgeTone = "neutral" | "new" | "ok" | "danger";

const BADGES: Record<BadgeTone, string> = {
  neutral: "bg-ink/8 text-ink",
  new: "bg-accent text-on-accent",
  ok: "bg-ok/14 text-ok",
  danger: "bg-danger/12 text-danger",
};

/** A status in a row: a booking's, an item's. Not a tap target. */
export function Badge({ tone, children, className }: { tone: BadgeTone; children: ReactNode; className?: string }) {
  return (
    <span
      className={`inline-flex items-center gap-1.5 rounded-full px-2.5 py-0.5 text-sm font-semibold ${BADGES[tone]} ${className ?? ""}`.trim()}
    >
      {children}
    </span>
  );
}
