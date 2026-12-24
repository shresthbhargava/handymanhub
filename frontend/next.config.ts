import type { NextConfig } from "next";
import { PHASE_PRODUCTION_BUILD } from "next/constants";
import { requireMediaOrigin } from "./src/lib/mediaOrigin";

const nextConfig: NextConfig = {
  // Plain files, no Next server: the app must open offline.
  output: "export",
  trailingSlash: true,
  // Both stop `next dev` from writing AGENTS.md into the project.
  agentRules: false,
  experimental: { agentUpgrade: false },
};

export default function config(phase: string): NextConfig {
  if (phase === PHASE_PRODUCTION_BUILD) requireMediaOrigin(process.env);
  return nextConfig;
}
