"use client";

import { LazyMotion, MotionConfig, domAnimation } from "motion/react";
import type { ReactNode } from "react";
import * as siteFonts from "./siteFonts";
import { SiteFooter } from "./SiteFooter";
import { SiteHeader, type SiteAccount } from "./SiteHeader";
import { useSiteMessages } from "./useSiteMessages";
import "./site.css";

type SiteShellProps = {
  account?: SiteAccount;
  hideMobileLogin?: boolean;
  children: ReactNode;
};

/**
 * Shared public-site wrapper: scopes Obsidian & Terracotta marketing CSS,
 * loads IBM Plex Sans + Instrument Serif + JetBrains Mono strictly on public
 * pages, and installs LazyMotion with `reducedMotion="user"`.
 */
export function SiteShell({ account, hideMobileLogin = false, children }: SiteShellProps) {
  const { s } = useSiteMessages();
  const fontVars = [
    siteFonts.displayLatin?.variable,
    siteFonts.instrumentSerif?.variable,
    siteFonts.jetbrainsMono?.variable,
  ]
    .filter(Boolean)
    .join(" ");

  return (
    <MotionConfig reducedMotion="user">
      <LazyMotion features={domAnimation} strict>
        <div className={`ds site flex min-h-dvh flex-col ${fontVars}`}>
          <a href="#site-main" className="site-skip">
            {s.nav.skipToContent}
          </a>
          <SiteHeader account={account} hideMobileLogin={hideMobileLogin} />
          <main id="site-main" className="flex-1">
            {children}
          </main>
          <SiteFooter />
        </div>
      </LazyMotion>
    </MotionConfig>
  );
}
