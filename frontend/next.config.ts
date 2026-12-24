import type { NextConfig } from "next";

const nextConfig: NextConfig = {
  // Plain files, no Next server: the app must open offline.
  output: "export",
  trailingSlash: true,
  // Both stop `next dev` from writing AGENTS.md into the project.
  agentRules: false,
  experimental: { agentUpgrade: false },
};

export default nextConfig;
