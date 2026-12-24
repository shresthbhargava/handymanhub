import type { Metadata } from "next";
import type { ReactNode } from "react";
import { I18nProvider } from "@/i18n/I18nProvider";
import { ServicesProvider } from "@/lib/services";
import "./globals.css";

export const metadata: Metadata = {
  title: "HunarSetu",
};

export default function RootLayout({ children }: { children: ReactNode }) {
  return (
    <html lang="hi">
      <body>
        <I18nProvider>
          <ServicesProvider>{children}</ServicesProvider>
        </I18nProvider>
      </body>
    </html>
  );
}
