import type { Metadata, Viewport } from "next";
import { Baloo_2, Mukta } from "next/font/google";
import type { ReactNode } from "react";
import { ServiceWorker } from "@/components/ServiceWorker";
import { I18nProvider } from "@/i18n/I18nProvider";
import { contentSecurityPolicy } from "@/lib/csp";
import { ServicesProvider } from "@/lib/services";
import "./globals.css";

export const metadata: Metadata = {
  title: "HunarSetu",
  manifest: "/manifest.webmanifest",
  // The Setu mark: the SVG where the browser takes it, the PNG where it does not.
  icons: {
    icon: [
      { url: "/icon.svg", type: "image/svg+xml" },
      { url: "/icons/icon-192.png", type: "image/png", sizes: "192x192" },
    ],
    apple: "/icons/icon-192.png",
  },
};

export const viewport: Viewport = {
  // Obsidian, day and night: the dark band at the top of every screen.
  themeColor: "#0e0e0d",
};

// Both are drawn for Devanagari and Latin together. next/font copies the files
// into the build, so they are served from here and saved for offline use.
// `subsets` is what is preloaded: Devanagari, as the first visit is in Hindi.
// The Latin files are still declared, and load when Latin text is shown.
const baloo = Baloo_2({
  subsets: ["devanagari"],
  weight: ["600", "700", "800"],
  display: "swap",
  variable: "--font-baloo",
});
const mukta = Mukta({
  subsets: ["devanagari"],
  weight: ["400", "600"],
  display: "swap",
  variable: "--font-mukta",
});

export default function RootLayout({ children }: { children: ReactNode }) {
  return (
    <html lang="hi" className={`${baloo.variable} ${mukta.variable}`}>
      <head>
        {/* Built into the pages. `next dev` needs eval, so it goes without. */}
        {process.env.NODE_ENV === "production" && (
          <meta httpEquiv="Content-Security-Policy" content={contentSecurityPolicy()} />
        )}
      </head>
      <body>
        <I18nProvider>
          <ServicesProvider>{children}</ServicesProvider>
        </I18nProvider>
        <ServiceWorker />
      </body>
    </html>
  );
}
