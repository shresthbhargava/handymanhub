/**
 * HunarSetu's mark: an H of two pillars joined by an arch, so the H is also a
 * setu, a bridge. Its own terracotta square, so it reads on dark and light.
 *
 * Beside the name it is decoration (aria-hidden). Standing alone, give it a
 * `title` and it is an image with that name.
 */
export function LogoMark({ size = 32, className, title }: { size?: number; className?: string; title?: string }) {
  const name = title ? { role: "img", "aria-label": title } : { "aria-hidden": true as const, focusable: "false" as const };
  return (
    <svg viewBox="0 0 64 64" width={size} height={size} className={className} data-logo-mark="" {...name}>
      <rect width="64" height="64" rx="14" fill="#c84b2a" />
      <rect x="13" y="14" width="8" height="36" rx="2" fill="#f4f1ea" />
      <rect x="43" y="14" width="8" height="36" rx="2" fill="#f4f1ea" />
      <path d="M21 38 Q32 22 43 38" fill="none" stroke="#f4f1ea" strokeWidth="6" strokeLinecap="round" />
    </svg>
  );
}
