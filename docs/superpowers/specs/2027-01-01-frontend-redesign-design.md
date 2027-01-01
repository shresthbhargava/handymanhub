# Frontend redesign: design

**Status:** approved by the owner on 2027-01-01. The owner asked to "use everything": the full scope below.

## Intent
HunarSetu should look like a real, trustworthy product, both to pilot partners and in interviews. It should also stay usable for its first users: rural tradespeople on cheap Android phones with weak signal, many reading Hindi first. The redesign covers the whole frontend: a public homepage, the login, every existing screen, and new customer screens.

## Goals
1. **Public homepage** at `/`, in Hindi and English. It says what HunarSetu is, how it works for workers, mentors and customers, and what the signed skill passport is, with "Verify a passport" and "Log in" as the two actions.
2. **Three-mode login.** Three large choices: *I'm a worker*, *I'm a mentor* (both use phone + PIN) and *I'm a customer* (email). A small "Staff login" link covers admins and assessors, who use email. The server still decides the role; a mismatch ("you chose worker but this is a mentor account") just goes to that role's home.
3. **One design system** applied to every existing screen: worker, mentor, assessor, admin and verify. Same tokens, components and type everywhere. Dark mode follows the phone's setting.
4. **Customer screens:**
   - find workers by trade and pincode;
   - a worker's profile, with rating and reviews;
   - book a worker;
   - my bookings, with cancel;
   - review a completed job.

   They use the existing customer API (`/api/v1/workers`, `/bookings`, `/reviews`, `/skills`). They appear only when `NEXT_PUBLIC_MARKETPLACE_ENABLED` is exactly `"true"`. Off, which is the pilot default, the customer card says booking opens after the pilot.

## Non-goals
- No new backend features or endpoints, and no payments.
- No change to what the pilot server allows: the marketplace stays closed there.

## Anti-goals (failure even if it looks good)
- **The worker app gets slower or stops working offline.** The JavaScript budget test (`e2e/budget.spec.ts`) must still pass.
- **Hindi text breaks or looks worse.**
- **Tap targets shrink below 48 px.**
- **The score is presented as a certificate anywhere.** The "experimental" label stays.

## Approaches
1. **Tailwind CSS v4 with a small set of our own components** (chosen). It adds no JavaScript at run time, fits the budget test, and gives one token system.
2. **A component library** (MUI, Chakra or similar). Rejected: it ships tens of kB of JavaScript, fails the budget, and hurts cheap phones.
3. **Keep plain CSS and restyle it by hand.** Rejected: no shared tokens, and hard to keep consistent across about 30 screens.

**Animation:** none from a library. One CSS entrance on the homepage hero, with `prefers-reduced-motion` respected.

## Visual direction (design lead's plan)
**Subject:** Indian worksites and the trades: measured work, tools, helmets, the work order. The product's signature object is the **skill passport card**, so it is the hero's visual.

**Palette:**

| Name | Hex | Use |
| --- | --- | --- |
| Site slate | `#22303F` | text, dark surfaces |
| Limewash | `#F6F7F2` | page background (cool, not cream) |
| Helmet yellow | `#F2B705` | the one bold accent: primary actions, the passport band |
| Pipe blue | `#2F6F9F` | links, secondary actions |
| Verified green | `#2E7D4F` | verified, success |
| Rule grey | `#C9CED4` | borders, dividers |

Dark mode inverts slate and limewash; yellow stays.

**Type:**
- **Baloo 2** for headings and **Mukta** for body. Both are made for Devanagari and Latin together.
- Both are self-hosted at build time with `next/font/google`, so they work offline once cached.
- A clear scale: 14 / 16 / 20 / 28 / 40 px. Body line-height is 1.6, higher for Devanagari.

**Layout:**
- Left-aligned and single-column on phones.
- The homepage hero has the headline and two actions on the left, and the passport card on the right (it stacks on phones).
- The "how it works" section has three role columns. They are not numbered, because they are roles, not steps.
- Cards are used only for real objects: the passport, a worker, a booking. Forms and lists are plain rows with rules.

**Principles:**
- Spend the boldness on the yellow passport band; everything else is quiet.
- No ALL-CAPS labels, no "→" on buttons, and no identical card grids.
- Buttons say exactly what happens ("Send my photos", "Book Ravi").

## Constraints
- Next.js 16 static export, next-intl for hi/en (keys stay at parity), the IndexedDB outbox and the service worker are unchanged.
- The existing vitest and Playwright tests keep passing. Tests may change only where the text or structure they check changed on purpose, never weakened.
- Accessibility: visible keyboard focus, AA contrast, labels on every input.

## Left to the builder
- Component names.
- How the existing CSS is migrated: screen by screen, deleting old classes as each is converted.
- Exact spacing values within the scale.
