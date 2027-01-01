import type { SVGProps } from "react";

// Drawn here rather than emoji, which some Windows browsers show as "??".
// Each is decorative: the text beside it says what it means.

type IconProps = SVGProps<SVGSVGElement>;

function Icon({ children, ...props }: IconProps) {
  return (
    <svg
      viewBox="0 0 24 24"
      width="24"
      height="24"
      fill="none"
      stroke="currentColor"
      strokeWidth={1.75}
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
      focusable="false"
      {...props}
    >
      {children}
    </svg>
  );
}

/** Setu, a bridge: the mark beside the name. */
export function BridgeMark(props: IconProps) {
  return (
    <svg viewBox="0 0 32 32" width="32" height="32" aria-hidden="true" focusable="false" {...props}>
      <rect width="32" height="32" rx="8" fill="var(--color-helmet)" />
      <path
        d="M5 21.5h22M7.5 21.5v-3.2a8.5 8.5 0 0 1 17 0v3.2M12 21.5v-4M16 21.5v-5.5M20 21.5v-4"
        fill="none"
        stroke="var(--color-site-slate)"
        strokeWidth="2.2"
        strokeLinecap="round"
      />
    </svg>
  );
}

export function HelmetIcon(props: IconProps) {
  return (
    <Icon {...props}>
      <path d="M2.5 17.5h19v-1.5H4.5V15a7.5 7.5 0 0 1 15 0v1" />
      <path d="M10 7.8V12M14 7.8V12" />
    </Icon>
  );
}

export function ChecklistIcon(props: IconProps) {
  return (
    <Icon {...props}>
      <rect x="5" y="4" width="14" height="17" rx="2" />
      <path d="M9 4V3h6v1M8.5 10l1.5 1.5 3-3M8.5 16l1.5 1.5 3-3" />
    </Icon>
  );
}

export function HouseIcon(props: IconProps) {
  return (
    <Icon {...props}>
      <path d="M4 11 12 4l8 7M6 9.5V20h12V9.5" />
      <path d="M10 20v-5h4v5" />
    </Icon>
  );
}

export function KeyIcon(props: IconProps) {
  return (
    <Icon {...props}>
      <circle cx="8" cy="15" r="4" />
      <path d="m11 12 8-8M16 7l2 2M14 9l1.5 1.5" />
    </Icon>
  );
}

export function GlobeIcon(props: IconProps) {
  return (
    <Icon {...props}>
      <circle cx="12" cy="12" r="8.5" />
      <path d="M3.5 12h17M12 3.5c2.5 2.6 3.5 5.4 3.5 8.5s-1 5.9-3.5 8.5c-2.5-2.6-3.5-5.4-3.5-8.5s1-5.9 3.5-8.5Z" />
    </Icon>
  );
}

/** A seal with a tick: a signature that checks out. */
export function SealIcon(props: IconProps) {
  return (
    <Icon {...props}>
      <path d="M12 2.8 14.2 4.5l2.8-.2.8 2.7 2.3 1.6-1 2.6 1 2.6-2.3 1.6-.8 2.7-2.8-.2L12 21.2 9.8 19.5 7 19.7l-.8-2.7-2.3-1.6 1-2.6-1-2.6 2.3-1.6L7 4.3l2.8.2Z" />
      <path d="m8.8 12.2 2.2 2.2 4.2-4.6" />
    </Icon>
  );
}

export function SignalIcon(props: IconProps) {
  return (
    <Icon {...props}>
      <path d="M5 19v-2M9.5 19v-5M14 19v-8M18.5 19V5" />
    </Icon>
  );
}

export function EyeIcon(props: IconProps) {
  return (
    <Icon {...props}>
      <path d="M2.5 12S6 5.5 12 5.5 21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12Z" />
      <circle cx="12" cy="12" r="2.75" />
    </Icon>
  );
}

export function TallyIcon(props: IconProps) {
  return (
    <Icon {...props}>
      <path d="M6 5v14M10 5v14M14 5v14M18 5v14M3.5 16 20.5 8" />
    </Icon>
  );
}
