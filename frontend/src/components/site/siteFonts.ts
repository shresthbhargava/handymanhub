import { IBM_Plex_Sans, Instrument_Serif, JetBrains_Mono } from "next/font/google";

/**
 * Marketing-only fonts — loaded strictly inside SiteShell on public routes.
 * Never imported by app routes (/login, /start, /worker, /mentor, /verify, etc.)
 * so field workers keep zero extra download overhead.
 */
export const displayLatin = IBM_Plex_Sans({
  subsets: ["latin"],
  weight: ["400", "500", "600", "700"],
  display: "swap",
  variable: "--font-display-latin",
});

export const instrumentSerif = Instrument_Serif({
  subsets: ["latin"],
  weight: ["400"],
  style: ["normal", "italic"],
  display: "swap",
  variable: "--font-instrument",
});

export const jetbrainsMono = JetBrains_Mono({
  subsets: ["latin"],
  weight: ["400", "500", "600"],
  display: "swap",
  variable: "--font-jetbrains",
});
