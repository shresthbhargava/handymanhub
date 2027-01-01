import type { SVGProps } from "react";

type IconProps = SVGProps<SVGSVGElement>;

function StrokeIcon({ children, ...props }: IconProps) {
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

export function MenuIcon(props: IconProps) {
  return (
    <StrokeIcon {...props}>
      <path d="M4 7h16M4 12h16M4 17h16" />
    </StrokeIcon>
  );
}

export function FlipIcon(props: IconProps) {
  return (
    <StrokeIcon {...props}>
      <path d="M4 10a8 8 0 0 1 13.7-5.6L20 6.5M20 6.5V2.5M20 6.5h-4" />
      <path d="M20 14a8 8 0 0 1-13.7 5.6L4 17.5M4 17.5v4M4 17.5h4" />
    </StrokeIcon>
  );
}

export function QrFrameIcon(props: IconProps) {
  return (
    <StrokeIcon {...props}>
      <rect x="3.5" y="3.5" width="6.5" height="6.5" rx="1" />
      <rect x="14" y="3.5" width="6.5" height="6.5" rx="1" />
      <rect x="3.5" y="14" width="6.5" height="6.5" rx="1" />
      <path d="M14 14h2.5v2.5H14zM18 18h2.5v2.5H18zM14 20.5h2.5M20.5 14v2.5" />
    </StrokeIcon>
  );
}

export function BoltIcon(props: IconProps) {
  return (
    <StrokeIcon {...props}>
      <path d="M13 2.5 5.5 13h6l-1 8.5L18.5 11h-6Z" />
    </StrokeIcon>
  );
}

export function PipeIcon(props: IconProps) {
  return (
    <StrokeIcon {...props}>
      <path d="M3 10h7v4H3zM14 3h4v7h-4zM10 10a4 4 0 0 0 4-4M10 14a8 8 0 0 0 8-8" />
    </StrokeIcon>
  );
}

export function TrowelIcon(props: IconProps) {
  return (
    <StrokeIcon {...props}>
      <path d="M3 18.5 12 4.5l4.5 9L3 18.5ZM14.5 12l5 5-2 2-3.5-3.5" />
    </StrokeIcon>
  );
}

export function RollerIcon(props: IconProps) {
  return (
    <StrokeIcon {...props}>
      <rect x="4" y="4" width="13" height="5.5" rx="1.5" />
      <path d="M17 6.75h2.5V12H11.5v3M10 15h3v5.5h-3z" />
    </StrokeIcon>
  );
}

