"use client";

import { useTranslations } from "next-intl";
import type hi from "@/i18n/messages/hi.json";

/** Which word a screen shows behind it (messages: screenWord). */
export type ScreenWordKey = keyof (typeof hi)["screenWord"];

/**
 * The giant, faint word behind a screen, as on the public site: texture, not
 * text to read. Drawn by CSS from its attribute (globals.css, .screen-word), so
 * it is in no one's way: not in the page's text, not read out, not tappable,
 * fixed behind everything and clipped to the window.
 * `calm` is a little less faint, for the login and the public check.
 */
export function ScreenWord({ word, tone = "quiet" }: { word: ScreenWordKey; tone?: "quiet" | "calm" }) {
  const t = useTranslations("screenWord");
  return <div aria-hidden="true" className="screen-word" data-screen-word={t(word)} data-tone={tone} />;
}
