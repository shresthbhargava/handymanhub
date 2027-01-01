import type { ElementType, ReactNode } from "react";

type CardProps = {
  /** The element it is: an article for a worker, a li in a list of bookings. */
  as?: ElementType;
  className?: string;
  children: ReactNode;
};

/** Only for real objects: a passport, a worker, a booking. Forms and lists are plain rows. */
export function Card({ as: Element = "div", className, children }: CardProps) {
  return (
    <Element className={`rounded-lg border border-line bg-surface p-5 ${className ?? ""}`.trim()}>{children}</Element>
  );
}
