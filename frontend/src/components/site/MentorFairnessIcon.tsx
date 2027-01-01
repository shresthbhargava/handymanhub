import type { SVGProps } from "react";

export function BalanceIconPlaceholder(props: SVGProps<SVGSVGElement>) {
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
      <path d="M12 3v18M6 21h12M4 7h16" />
      <path d="m6 7-3 7h6l-3-7ZM18 7l-3 7h6l-3-7Z" />
    </svg>
  );
}

