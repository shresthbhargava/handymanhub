import { defineConfig, devices } from "@playwright/test";

// Use a browser that is already installed instead of the one Playwright downloads.
const executablePath = process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE;

/** The tests run against the real backend: start it with scripts/e2e-stack.sh up. */
export default defineConfig({
  testDir: "e2e",
  // Not test-results itself, which Playwright would empty: the stack's PIDs and logs are there.
  outputDir: "test-results/playwright",
  forbidOnly: !!process.env.CI,
  use: {
    baseURL: "http://localhost:3000",
    trace: "off",
    launchOptions: executablePath ? { executablePath } : {},
  },
  // Chromium only, sized like the pilot's phones.
  projects: [{ name: "chromium", use: { ...devices["Pixel 7"] } }],
  webServer: {
    command: "npm run build && npx --yes serve@14 out -l 3000",
    url: "http://localhost:3000",
    env: {
      NEXT_PUBLIC_API_BASE_URL: "http://localhost:8081",
      // moto: where the presigned photo URLs point.
      NEXT_PUBLIC_MEDIA_ORIGIN: "http://127.0.0.1:9000",
      // Where the passport QR codes point: this same app, under another
      // origin than the one it is opened on, so that a link built from the
      // page's own address would show. The backend allows both for CORS.
      NEXT_PUBLIC_VERIFY_ORIGIN: "http://127.0.0.1:3000",
      // The worker's passport page; off unless exactly "true".
      NEXT_PUBLIC_PASSPORT_ENABLED: "true",
      // The worker's "My bookings" link; off unless exactly "true".
      NEXT_PUBLIC_BOOKINGS_ENABLED: "true",
      // The customer screens; off unless exactly "true". The e2e stack runs
      // without the pilot profile, so its marketplace is open.
      NEXT_PUBLIC_MARKETPLACE_ENABLED: "true",
      // Customer sign-up (/register/); off unless exactly "true". The e2e
      // stack's backend has registration on, as every non-pilot server does.
      NEXT_PUBLIC_REGISTRATION_ENABLED: "true",
      // The e2e stack signs with the public RFC 8032 TEST 1 key, which a
      // production build otherwise drops (src/lib/passport/check.ts).
      NEXT_PUBLIC_PASSPORT_ALLOW_TEST_KEY: "true",
    },
    reuseExistingServer: !process.env.CI,
    timeout: 180_000,
  },
});
