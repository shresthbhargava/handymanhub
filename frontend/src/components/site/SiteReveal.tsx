"use client";

import { m } from "motion/react";
import type { ReactNode } from "react";

const EASE = [0.22, 1, 0.36, 1] as const;

type SiteRevealProps = {
  children: ReactNode;
  className?: string;
  delay?: number;
  y?: number;
};

/**
 * Subtle calibrated settle on scroll. Uses LazyMotion's lightweight `m` component
 * and honours <MotionConfig reducedMotion="user"> automatically.
 * Falls back to static render if IntersectionObserver is unavailable (older WebViews / jsdom).
 * Never wrap above-the-fold hero H1 copy so LCP paints immediately.
 */
export function SiteReveal({ children, className, delay = 0, y = 18 }: SiteRevealProps) {
  if (typeof IntersectionObserver === "undefined") {
    return <div className={className}>{children}</div>;
  }

  return (
    <m.div
      initial={{ opacity: 0.99, y }}
      whileInView={{ opacity: 1, y: 0 }}
      viewport={{ once: true, amount: "some" }}
      transition={{ duration: 0.48, delay, ease: EASE }}
      className={className}
    >
      {children}
    </m.div>
  );
}
