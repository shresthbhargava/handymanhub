import type { Metadata, Viewport } from "next";
import type { ReactNode } from "react";
import { ServiceWorker } from "@/components/ServiceWorker";
import { I18nProvider } from "@/i18n/I18nProvider";
import { contentSecurityPolicy } from "@/lib/csp";
import { ServicesProvider } from "@/lib/services";
import "./globals.css";

export const metadata: Metadata = {
  title: "HunarSetu",
  manifest: "/manifest.webmanifest",
  icons: { icon: "/icons/icon-192.png", apple: "/icons/icon-192.png" },
};

export const viewport: Viewport = {
  themeColor: "#0f766e",
};

export default function RootLayout({ children }: { children: ReactNode }) {
  return (
    <html lang="hi">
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
