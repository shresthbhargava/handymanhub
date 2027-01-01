# Frontend Redesign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A public homepage, a three-mode login, one design system across every screen, and customer screens behind a flag.

**Architecture:**
- Tailwind CSS v4 (zero runtime JS) provides the tokens from the spec. A small set of our own components (`Button`, `Field`, `Card`, `PageShell`) lives in `frontend/src/components/ui/`.
- Fonts are self-hosted with `next/font/google`.
- Each existing screen is converted in place, and its old CSS classes are deleted as it goes.
- Customer screens call the existing marketplace API and render only when `NEXT_PUBLIC_MARKETPLACE_ENABLED === "true"`.

**Tech Stack:** Next.js 16 static export, React 19, TypeScript, Tailwind CSS v4 (`tailwindcss`, `@tailwindcss/postcss`), next-intl, Vitest, Playwright.

**Spec:** `docs/superpowers/specs/2027-01-01-frontend-redesign-design.md`. Read its Visual direction section before any task: the palette hex values, type scale and principles are binding.

## Global Constraints
- **Only new dependencies allowed:** `tailwindcss` and `@tailwindcss/postcss`. No component, animation or icon libraries.
- **`e2e/budget.spec.ts` must still pass:** the JS budget is unchanged. Offline behaviour (service worker, outbox) is unchanged.
- **Tap targets:** at least 48 px high. Visible focus ring. AA contrast. Every input has a label.
- **Copy:**
  - hi and en keys at parity (the existing messages parity test);
  - no ALL-CAPS labels, and no "→" on buttons;
  - buttons name their action;
  - the "experimental, not a certificate" label stays wherever a score or level appears.
- **Dark mode** follows `prefers-color-scheme`. Only one CSS entrance animation, on the homepage hero, disabled under `prefers-reduced-motion`.
- **Existing tests keep passing.** A test may change only where the text or structure it checks changed on purpose. Never weaken one or delete one to get green.
- **Before every commit:** in `frontend/`, run `npm run lint && npx tsc --noEmit && npm test && npm run build`, all exiting 0.
- **Look at every changed screen** with Playwright screenshots at 390×844 and 1280×800, light and dark, and fix what looks broken before committing. Save the screenshots under `.superpowers/` (git-ignored).

## Review Focus
1. **A worker who picks "I'm a customer" (or any mismatch):** logging in succeeds and lands on their real role's home, never an error or a blank page. Test: `loginModeMismatchGoesToTheAccountsOwnHome` (Task 1).
2. **Long Hindi strings:** they wrap without overflowing buttons or cards at 360 px wide. Covered by the screenshot check and a vitest snapshot of the longest Hindi button (Task 2).
3. **Marketplace flag off (the pilot):** the customer card explains booking opens after the pilot, and no customer route calls the API. Test: `customerScreensAreHiddenWhenTheMarketplaceIsOff` (Task 3).
4. **A customer booking API error:** 404 for a linked listing, 409 for an overlap, or offline. It shows a clear message and the form keeps its input. Test: `aRefusedBookingKeepsTheFormAndSaysWhy` (Task 3).
5. **An offline worker opening the app:** the home screen and capture still work offline after the restyle. The existing `e2e/offline.spec.ts` must pass unchanged.

---

### Task 1: Design system, homepage and three-mode login

**Files:**
- Create:
  - `frontend/postcss.config.mjs`
  - `frontend/src/components/ui/{Button,Field,Card,PageShell}.tsx` with tests
  - `frontend/src/app/HomePage.tsx`
  - `frontend/src/lib/marketplaceEnabled.ts`
- Modify:
  - `frontend/package.json`
  - `frontend/src/app/globals.css` (Tailwind import plus the spec's tokens as `@theme` variables; old rules stay until Task 2 converts their screens)
  - `frontend/src/app/layout.tsx` (fonts)
  - `frontend/src/app/page.tsx` (the homepage)
  - `frontend/src/app/login/page.tsx`
  - hi/en messages
  - `e2e/login.spec.ts`

**Interfaces (produces):**
- `Button({ variant: "primary" | "secondary" | "quiet", ...buttonProps })`
- `Field({ label, hint?, error?, ...inputProps })`
- `Card({ as?, children })`
- `PageShell({ title, children, actions? })`
- `marketplaceEnabled(): boolean`: true only when `process.env.NEXT_PUBLIC_MARKETPLACE_ENABLED === "true"`.

- [ ] **Step 1: Write the failing tests:**
  - `homepageShowsBothActions`: "Log in" and "Verify a passport" links are present, in hi and in en.
  - `loginOffersThreeModesAndStaff`: three mode buttons (worker, mentor, customer) and a "Staff login" link.
  - `workerAndMentorModesShowPhoneAndPin` and `customerAndStaffShowEmail`.
  - `loginModeMismatchGoesToTheAccountsOwnHome`: choose worker, log in with a mentor's PIN, land on `/mentor/`.
  - `customerCardSaysBookingOpensAfterThePilot`, when the flag is off.
- [ ] **Step 2: Run `npm test`.** The new tests fail.
- [ ] **Step 3: Implement** the Tailwind setup, tokens, fonts, the four components, the homepage (spec: passport-card hero, three role columns, trust and privacy, footer) and the new login. A signed-in user opening `/` still goes to their `ROLE_HOME`, as today. Keep the login's existing rules and error handling.
- [ ] **Step 4: Update `e2e/login.spec.ts`** for the new mode step. Its assertions stay as strict.
- [ ] **Step 5: Run the full checks and the screenshot review.** Commit: `feat(frontend): design system, homepage and three-mode login`.

### Task 2: Restyle every existing screen

**Files:**
- Modify every page under `frontend/src/app/{worker,mentor,assessor,admin,verify}/` and the shared components in `frontend/src/components/`, using Task 1's components and tokens.
- Delete the old CSS in `globals.css` once nothing uses it.

- [ ] **Step 1:** Add the test `longestHindiButtonFits`: render the longest hi button label in `Button` at 360 px and assert it has no horizontal overflow (`scrollWidth <= clientWidth`).
- [ ] **Step 2: Convert the screens** one area at a time: worker, then mentor, assessor, admin, verify. After each area, run its existing tests, update selectors only where the structure changed on purpose, do the screenshot review, and commit (`style(frontend): <area> on the design system`).
- [ ] **Step 3:** When every area is done, delete the unused CSS and run the full checks, including `npm run build`. CI runs Playwright, including `offline.spec.ts` and `budget.spec.ts`.

### Task 3: Customer screens behind the marketplace flag

**Files:**
- Create:
  - `frontend/src/app/customer/page.tsx` (find workers)
  - `frontend/src/app/customer/worker/page.tsx` (`?id=`: profile, rating, reviews)
  - `frontend/src/app/customer/book/page.tsx` (`?worker=`)
  - `frontend/src/app/customer/bookings/page.tsx` (my bookings, with cancel and review)
  - `frontend/src/lib/api/customer.ts`, with tests
  - `e2e/customer.spec.ts`
- Modify:
  - `frontend/src/lib/services.tsx` (`ROLE_HOME.CUSTOMER`: `/customer/` when `marketplaceEnabled()`, otherwise `/`)
  - `frontend/playwright.config.ts` (`NEXT_PUBLIC_MARKETPLACE_ENABLED: "true"`)
  - hi/en messages

**Interfaces:**
- Consumes the existing API, with exact paths read from the controllers:
  - `GET /api/v1/skills`
  - `GET /api/v1/workers?skill=&pincode=` (check `WorkerController` for the real parameter names)
  - `GET /api/v1/workers/{id}` and `GET /api/v1/workers/{id}/rating`
  - `GET /api/v1/reviews/worker/{id}`
  - `POST /api/v1/bookings`
  - `GET /api/v1/bookings/customer/{customerId}`
  - `PATCH /api/v1/bookings/{id}/status` (cancel)
  - `POST /api/v1/reviews`
- The customer id comes from the login response (`customerId`), as the README describes.

- [ ] **Step 1: Write the failing tests:**
  - `customerScreensAreHiddenWhenTheMarketplaceIsOff`: with the flag off, `/customer/` shows the "opens after the pilot" note and makes no API call.
  - `searchListsWorkersForTradeAndPincode`.
  - `aRefusedBookingKeepsTheFormAndSaysWhy`: 404, 409 and network error each show their own message, and the inputs keep their values.
  - `cancelAsksForConfirmation`.
  - `reviewOnlyAfterCompleted`.
- [ ] **Step 2: Implement** the four screens with Task 1's components. A worker card is a real `Card`, showing name, trade, rating and pincode area. The booking form has the date, the duration in days, and notes. The screens are online-only; offline, they show the existing offline note.
- [ ] **Step 3: Write the e2e test `customerBooksAWorker`** on the e2e stack (no pilot profile, marketplace open): register a customer, search, book, see it under My bookings, cancel.
- [ ] **Step 4: Run the full checks and the screenshot review.** Commit: `feat(frontend): customer screens behind NEXT_PUBLIC_MARKETPLACE_ENABLED`.
