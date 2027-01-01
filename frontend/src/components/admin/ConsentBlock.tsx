"use client";

import { useTranslations } from "next-intl";
import type { ConsentText } from "@/lib/api/types";

export type Method = "SELF" | "WITNESSED";

const METHODS = [
  { value: "SELF", icon: "🙋", label: "self" },
  { value: "WITNESSED", icon: "👀", label: "witnessed" },
] as const;

/** The whole text. Its headings are marked "#" or "**"; every other line is shown as written. */
export function Wording({ consent, className }: { consent: ConsentText; className?: string }) {
  return (
    // A document to read: a surface of its own, and a measure short enough to follow.
    <div
      lang={consent.language}
      className={`grid max-w-prose gap-3 rounded-lg border border-line bg-surface p-5 wrap-anywhere ${className ?? ""}`.trim()}
    >
      {consent.text
        .split("\n")
        .filter((line) => line.trim())
        .map((line, i) => {
          if (line.startsWith("# ")) return <h3 key={i} className="mt-2 text-lg first:mt-0">{line.slice(2)}</h3>;
          const bold = /^\*\*(.+)\*\*$/.exec(line.trim());
          return <p key={i}>{bold ? <strong className="font-semibold">{bold[1]}</strong> : line}</p>;
        })}
    </div>
  );
}

type Props = {
  consent: ConsentText;
  method: Method | null;
  onMethod: (method: Method) => void;
  agreed: boolean;
  onAgreed: (agreed: boolean) => void;
};

export function ConsentBlock({ consent, method, onMethod, agreed, onAgreed }: Props) {
  const t = useTranslations("admin");
  return (
    <>
      <p>{t("consentVersion", { version: consent.version })}</p>
      <Wording consent={consent} />
      <fieldset className="checklist">
        <legend>{t("method")}</legend>
        {METHODS.map(({ value, icon, label }) => (
          <label key={value}>
            <input type="radio" name="method" checked={method === value} onChange={() => onMethod(value)} />
            <span aria-hidden="true">{icon}</span> {t(label)}
          </label>
        ))}
      </fieldset>
      <div className="checklist">
        <label>
          <input type="checkbox" required checked={agreed} onChange={(e) => onAgreed(e.target.checked)} />
          {t("agreed")}
        </label>
      </div>
    </>
  );
}
