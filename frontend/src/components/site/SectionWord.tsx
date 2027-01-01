type SectionWordProps = {
  word: string;
  /** light: on cotton or linen; dark: on obsidian; photo: over a darkened photo. */
  tone?: "light" | "dark" | "photo";
  align?: "start" | "end" | "center";
  place?: "top" | "middle" | "bottom";
  /** The parent sits in a centred column: let the word reach the section's full width. */
  bleed?: boolean;
};

/**
 * The giant, faint word behind a section: texture, not text to read.
 * Its parent must be `relative isolate` so the word sits over the section's
 * background and under its content. Hidden from screen readers; the section's
 * own heading says what the section is.
 */
export function SectionWord({ word, tone = "light", align = "start", place = "bottom", bleed = false }: SectionWordProps) {
  return (
    <div aria-hidden="true" data-site-word="" data-bleed={bleed || undefined} className="site-word-frame">
      <span className="site-word" data-tone={tone} data-align={align} data-place={place}>
        {word}
      </span>
    </div>
  );
}
