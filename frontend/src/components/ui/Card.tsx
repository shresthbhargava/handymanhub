import type { ElementType, HTMLAttributes, ReactNode } from "react";

type CardProps = HTMLAttributes<HTMLElement> & {
  /** The element it is: an article for a worker, a li in a list of bookings. */
  as?: ElementType;
  className?: string;
  children: ReactNode;
};

/** Only for real objects: a passport, a worker, a booking. Forms and lists are plain rows. */
export function Card({ as: Element = "div", className, children, ...props }: CardProps) {
  return (
    <Element className={`rounded-lg border border-line bg-surface p-5 ${className ?? ""}`.trim()} {...props}>
      {children}
    </Element>
  );
}
