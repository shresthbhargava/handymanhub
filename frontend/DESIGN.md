# HunarSetu Public Website — Design Specification

**Branch:** `antigravity/site` (from `main` at `9fb24f5`)  
**Scope:** Public marketing pages only (`/`, `/how-it-works/`, `/workers/`, `/mentors/`, `/customers/`, `/about/`, `/faq/`, plus shared `SiteHeader` and `SiteFooter`).  
**Protected App Routes (untouched):** `/login/`, `/start/`, `/worker/*`, `/mentor/*`, `/assessor/*`, `/admin/*`, `/customer/*`, `/verify/`.

---

## 0. Open Inputs & Technical Risks Found in the Repo

Before building, please confirm these items discovered while auditing `main`:

1. **Missing `frontend/public/photos/`:** Neither `main` nor any remote branch contains `frontend/public/photos/`. `frontend/public/` currently holds only `manifest.webmanifest` and `icons/icon-{192,512}.png`. Section 6 specifies the exact photo manifest (filenames, aspect ratios, subjects, WebP/AVIF targets, and alt-text briefs). Please confirm whether you will supply real pilot/documentary photos or whether we should generate/source illustrative trade photography (clearly depicting tools and hands, never posed as named real users).
2. **`[REFERENCE SITES]` placeholder:** The brief left `[REFERENCE SITES]` unfilled. The direction below stands on its own — inspired by architectural site monographs, documentary photo essays, and tactile industrial print objects (measuring tapes, laminated badges, ledger sheets). Share any references if you want the visual tone nudged before build starts.
3. **Service worker precache (`scripts/build-sw.mjs`):** On `main`, `build-sw.mjs` precaches **every file in `out/`**. Dropping marketing photos and marketing-only JS chunks into `out/` will increase offline install size for workers on weak signal unless we either keep photo assets ultra-compact (≤ ~350–450 KB total across all WebP/AVIF variants) or add an explicit exclude rule in `build-sw.mjs` for `/photos/` and marketing-only routes. I have **not** changed `build-sw.mjs` yet; please say whether you prefer keeping it untouched (ultra-light photo budget) or excluding `/photos/` from the app's offline precache.
4. **Honesty & existing test invariants:** Every existing test in `src/app/page.test.tsx`, `src/i18n/messages.test.ts`, `src/components/ui/noEmoji.test.ts`, `src/lib/csp.test.ts`, and `e2e/budget.spec.ts` remains intact. `src/i18n/messages/{hi,en}.json` stay untouched; new marketing copy lives in `src/i18n/messages/site/{hi,en}.json` with matching key parity and a no-emoji check.
5. **Dark mode + Tailwind v4 scoping:** `src/app/globals.css` disables Tailwind's default palette/type/radius scales and switches tokens via `@media (prefers-color-scheme: dark)`. All extra marketing tokens, display scale utilities, photo duotone grades, and keyframes will live in `src/components/site/site.css`, imported **only** by marketing routes.

---

## 1. Concept — "The Worksite Ledger & The Yellow Badge"

**Thesis:** HunarSetu treats manual trades with the quiet authority of an engineering drawing and the human warmth of a documentary photograph. No SaaS froth, no glowing gradients, no borrowed startup tropes.

The site feels like opening a real **site supervisor's ledger** beside a **laminated yellow skill badge** resting on a steel bench:

- **Physical anchors:** Hairline drafting rules (`1px #C9CED4`), measuring-tape tick bands (the existing `.ruler` utility), punched lanyard slot, dashed tear-off signature strip, tabular numerals (`tabular-nums`), and warm/slate documentary photographs of hands, copper wiring, brass valves, mortar trowels, and plumb lines.
- **One loud object:** The **Helmet Yellow (`#F2B705`) Skill Passport card** is the only loud element on screen. Everything surrounding it — typography, photography, rules, whitespace — builds tension toward that physical badge and its verifiable Ed25519 signature.
- **Bilingual equality:** Hindi (`hi`, default) is never an afterthought squeezed beneath English. Both languages have bespoke display tracking, line-heights accommodating Devanagari matras (`ऊ/ू/ि/ी/ं/ँ`), and natural, plain spoken phrasing.
- **Radical honesty as brand voice:** Research pilot status, experimental score label (`प्रयोगात्मक — यह प्रमाणपत्र नहीं है` / `Experimental — not a certification`), future rollout of passports & booking, and the limits of counts vs. certificates are stated plainly and visibly — never hidden in footnotes.

### Explicit Anti-Patterns (Strictly Forbidden)
- No ALL-CAPS eyebrow labels above sections (use sentence-case labels or hairline metadata).
- No `"→"` arrows appended to links or buttons.
- No rows of identical rounded cards (alternate asymmetric photo plates, dark slate bands, hairline ledger rows, pinned split stories, and ruled `<dl>` tables).
- No purple gradients, blur orbs, neon glows, or glassmorphic card soup.
- No emoji anywhere (verified by `noEmoji.test.ts` + new site-message parity test). All icons are clean inline SVGs from `src/components/ui/icons.tsx` (plus 3–4 stroke-matched trade icons if needed).
- No fake statistics, fake user counts, fake testimonials, fake partner logos, or fake certifications. Every example card and verification demo is explicitly stamped `नमूना / Example`.

---

## 2. Colour System & Contrast Rules

Reuses the exact brand palette from `src/app/globals.css` — zero new brand hues.

| Token | Light Hex | Dark Hex | Role & Contrast Notes |
| --- | --- | --- | --- |
| `--color-page` (Limewash / Slate) | `#F6F7F2` | `#22303F` | Primary canvas. Cool architectural paper in light, steel worksite slate in dark. |
| `--color-surface` | `#FFFFFF` | `#2B3B4D` | Passport card body, elevated ledger plates, photo mats. |
| `--color-foot` (Deep Slate) | `#22303F` | `#18222D` | High-drama dark feature bands (hero badge stage, signature check band, footer). |
| `--color-ink` | `#22303F` | `#F6F7F2` | Headlines & body text (`~13.1:1` in light, `~12.6:1` in dark — exceeds AAA). |
| `--color-muted` | `#5A6675` | `#B4BEC8` | Captions, secondary prose (`5.4:1` light, `5.9:1` dark — passes AA comfortably). |
| `--color-line` | `#C9CED4` | `#465566` | Hairline drafting rules, ledger row dividers, ledger borders. |
| `--color-field` | `#6B7683` | `#8A96A3` | Input borders (`≥ 3:1` non-text contrast). |
| `--color-helmet` (Accent) | `#F2B705` | `#F2B705` | **One loud accent:** passport header band, primary CTA, active scroll ruler, focus rings on dark slate. Always paired with `#22303F` (`~9.1:1` contrast). |
| `--color-pipe` (Blue) | `#2F6F9F` | `#8CC0E6` | Links, active keyboard focus on light canvas (`5.1:1` light, `6.8:1` dark). Never use `#2F6F9F` on `#22303F` slate (`2.5:1`). |
| `--color-verified` (Green) | `#2E7D4F` | `#7CCB9A` | Genuine signature seal, verified check states (`4.9:1` light, `6.4:1` dark). |
| `--color-danger` | `#A8322D` | `#F29B93` | "Not genuine" tampered alert state (`6.1:1` light, `6.3:1` dark). |

**Focus ring rule:** `outline: 3px solid var(--color-focus); outline-offset: 3px;` everywhere. Inside any dark slate band (`bg-foot` / `bg-site-slate`), override `--color-focus: var(--color-helmet)`.

**Photography grading:**
- **Hero / dark bands:** Warm shadow + subtle `#22303F` slate gradient scrim (`rgba(24,34,45,0.82)` → `rgba(24,34,45,0.35)` → transparent) so overlaid Hindi/English headlines exceed 7:1 contrast.
- **Editorial story plates:** Subtle warm industrial grade (`contrast(1.04) saturate(0.88)`), optionally a crisp `#22303F` slate duotone treatment on secondary background plates (`mix-blend-mode: multiply` over `#E8EBE4` / `#F6F7F2` or light `#F2B705` amber highlight wash on scroll chapter 03).

---

## 3. Typography System

**Fonts (self-hosted at build time via `next/font/google`, zero runtime CDN calls, compatible with strict CSP `default-src 'self'`):**
- **Devanagari & Shared Body:** Existing `Baloo 2` (weights `600, 700, 800`) and `Mukta` (weights `400, 600`) loaded in `src/app/layout.tsx` — zero impact on app routes.
- **English Editorial Display (marketing routes only):** `Bricolage Grotesque` (weights `600, 700, 800`, `subsets: ["latin"]`, variable `--font-display-latin`), imported **strictly** inside the marketing site wrapper (`src/components/site/siteFonts.ts`). CSS maps `:lang(en) .site-display` to `var(--font-display-latin), var(--font-baloo), sans-serif` and `:lang(hi) .site-display` to `var(--font-baloo), sans-serif`.
  - *Trade-off note:* Adds one Latin-only font (~22–28 kB woff2) strictly on marketing routes; app routes download zero bytes of it. If you prefer keeping strictly two font families everywhere for even leaner pages, we can use `Baloo 2` for both scripts with tighter English tracking.

### Fluid Marketing Type Scale (scoped to `.site` in `site.css`)

| Role | CSS Value (`clamp`) | Mobile (390px) | Desktop (1440px) | Line-Height (`en` / `hi`) | Tracking (`en` / `hi`) | Weight |
| --- | --- | --- | --- | --- | --- | --- |
| Display Hero (`h1` on `/`) | `clamp(2.65rem, 6.4vw, 5.5rem)` | ~42 px | ~88 px | `0.98` / `1.22` | `-0.035em` / `-0.005em` | 800 |
| Sub-page Hero (`h1`) | `clamp(2.2rem, 5vw, 4.25rem)` | ~35 px | ~68 px | `1.04` / `1.25` | `-0.03em` / `0` | 800 |
| Section Display (`h2`) | `clamp(1.75rem, 3.6vw, 3rem)` | ~28 px | ~48 px | `1.08` / `1.28` | `-0.025em` / `0` | 700–800 |
| Ledger / Feature (`h3`) | `clamp(1.25rem, 2vw, 1.65rem)` | ~20 px | ~26 px | `1.22` / `1.45` | `-0.015em` / `0` | 700 |
| Lead Paragraph | `clamp(1.0625rem, 1.5vw, 1.25rem)` | ~17 px | ~20 px | `1.55` / `1.75` | `0` | 400 |
| Body Copy | `1rem` (16 px) | 16 px | 16 px | `1.6` / `1.75` | `0` | 400 |
| Micro / Meta / Ruler Label | `0.875rem` (14 px floor) | 14 px | 14 px | `1.5` / `1.7` | `0` | 400–600 |
| Tabular Ledger Counters | `clamp(1.75rem, 3vw, 2.5rem)` | 28 px | 40 px | `1.0` | `-0.02em`, `tabular-nums` | 800 |

- **No sub-14px text** anywhere on marketing pages (protects readability on cheap 360px Android screens).
- **Devanagari protection:** Always wrap Hindi headlines with generous vertical padding (`pt-1 pb-1.5`) when inside `overflow-hidden` clip-reveal masks so upper matras (`ै`, `ी`, `ं`) and lower matras (`ु`, `ू`, `ृ`) never slice off.
- **Line measure:** Prose capped at `60ch` (`44ch` on hero leads). Never full-width paragraphs across 1440px.

---

## 4. Motion Choreography & Library Isolation

**Bundle boundary (hard requirement):**
- Zero motion libraries in `src/app/layout.tsx`, `src/components/ui/*`, or any app route (`/login/`, `/start/`, `/worker/*`, `/mentor/*`, `/assessor/*`, `/admin/*`, `/customer/*`, `/verify/`).
- Marketing pages import **`motion` (v12+)** lazily via `<LazyMotion features={domAnimation} strict>` inside `src/components/site/` only (~15–18 kB gzipped on marketing routes; 0 bytes on app routes).
- **No Lenis / smooth-scroll hijacking:** Native momentum scrolling feels faster and more trustworthy on budget Android Chrome, preserves keyboard PageDown / find-in-page, and avoids layout jitter. Scroll storytelling uses `position: sticky` + `useScroll` / `useTransform` on compositor-only properties.

### Motion Grammar (Inspired by Workshop Tools: Caliper, Plumb Bob, Rubber Stamp)
- **Easing:** Calibrated mechanical settle — `[0.22, 1, 0.36, 1]` (crisp initial release, dead-stop landing, no floaty rubber bounce).
- **Properties allowed:** `transform`, `opacity`, `clip-path` only. Never animate `width`, `height`, `top`, `left`, `filter: blur`, or `box-shadow` continuously.
- **Signature interactions:**
  1. **3D Skill Passport (`PassportCard3D`):**
     - Pointer tilt on `(hover: hover) and (pointer: fine)` capped at `±9deg` (`rotateX`/`rotateY`) with a diagonal lamination sheen translated smoothly across the card.
     - Accessible button toggle ("देखें QR कोड" / "Show QR code", ≥ 48px) flips the card `180deg` around Y axis (`backface-visibility: hidden`) to reveal the real SVG QR path (`qrPath()` from `src/lib/passport/qr.ts`, pointing at an example `/verify/` message — never claiming a live passport).
     - Subtle scroll-linked parallax settle as the hero leaves the viewport.
  2. **Interactive Offline Verify Demo (`VerifyPassportDemo`):**
     - Real in-browser Ed25519 verification via `verifyPassport()` (`src/lib/passport/verify.ts`) using an embedded **example-only** Ed25519 public key and signed compact JWS token (`src/components/site/examplePassport.ts`). **Zero network requests.**
     - Visitor can tap **`यह पासपोर्ट जाँचें` / `Check this passport`**: runs a crisp 3-step check sequence (Read header & key → Verify Ed25519 bytes → Result) and settles with a stamped seal onto **Genuine (`असली`)**.
     - Visitor can tap **Edit a count** (`12` → `13`, `5` → `6`, etc.): re-encodes only the payload bytes while keeping the original signature untouched. Running the check genuinely fails Ed25519 verification and snaps cleanly to **Not genuine (`असली नहीं`)** with `role="alert"` and danger border. Includes a one-tap **Reset example** button.
  3. **Scroll-Driven Story Rail (`/how-it-works/`):**
     - Desktop: Sticky left visual stage crossfading full-bleed photo plates + live passport assembly, paired with right scrolling story chapters and a vertical helmet-yellow measuring-tape progress line (`scaleY` linked to `useScroll`).
     - Mobile (`< 1024px`): Stacked vertical rhythm with compact sticky top tick-ruler progress bar (`scaleX`) — zero awkward nested scroll traps on 360px phones.
  4. **Photo & Headline Reveals (`SiteReveal`):**
     - Short vertical settle (`translateY: 18px -> 0`, `opacity: 0 -> 1`, `450ms`), `viewport={{ once: true, amount: 0.2 }}`. Never hides above-the-fold hero copy at initial paint (LCP stays crisp at `opacity: 1` immediately).
- **`prefers-reduced-motion: reduce`:**
  - Wrapped in `<MotionConfig reducedMotion="user">` + CSS media query fallback.
  - Disables 3D tilt, flip duration (instant swap), parallax, scroll reveals (immediately visible), and verification step delays (immediate cryptographic verdict).

---

## 5. Layout System, Shared Chrome & Wireframes

**Container & Grid:**
- Content max-width: `75rem` (`1200px`), horizontal padding `1rem` (360–639px) / `2rem` (640px+), full-bleed bands break out to `100vw`.
- Vertical rhythm: `py-14` mobile → `py-24` desktop (`56–96px`), tighter on dark slate strip transitions.
- Minimum tap target: **`48 × 48 px`** on every link, button, toggle, accordion summary, and mobile nav item.

### Shared Header (`SiteHeader`)
- Sticky top bar (`z-40`), transitions from transparent/limewash to crisp opaque/95%-limewash (`border-b border-line`) after `scrollY > 24`. Dark mode uses slate `#22303F`.
- **Desktop (≥ 1024px):**
  ```
  [BridgeMark हुनरसेतु]    कैसे चलता है   कामगार   मेंटर   ग्राहक   हमारे बारे में   सवाल    [🌐 English]  [लॉग इन करें]
  ```
  (On `/` when a customer is signed in: shows `{name} के नाम से लॉग इन` + `लॉग आउट` instead of `लॉग इन करें`, preserving exact `HomePage` behaviour.)
- **Mobile (< 1024px):**
  ```
  [BridgeMark हुनरसेतु]                                           [🌐 EN]  [मेनू]
  ```
  Opening `मेनू` reveals a clean full-width slate/limewash drawer with 48px+ nav links, `लॉग इन करें`, and `पासपोर्ट जाँचें`, keyboard focus management, and `Escape` close.
- **Note on `/login/` mobile check:** On `/`, the hero directly below also contains `लॉग इन करें` and `पासपोर्ट जाँचें`, keeping mobile single-thumb access effortless.

### Shared Footer (`SiteFooter`)
Dark slate (`#22303F`, dark mode `#18222D`), yellow focus ring override, full-width ruler top edge:
```
─────────────────────────────────────────────────────────────────────────────── (ruler edge)
[BridgeMark] हुनरसेतु                              वेबसाइट              ऐप
आपके हुनर का सबूत                                  होम                 लॉग इन करें
                                                  कैसे चलता है         पासपोर्ट जाँचें
[FlaskIcon] प्रयोगात्मक — यह प्रमाणपत्र नहीं है      कामगार              स्टाफ़ लॉग इन
शोध पायलट। पासपोर्ट और बुकिंग पायलट के बाद।        मेंटर               ग्राहक
                                                  हमारे बारे में        सवाल
───────────────────────────────────────────────────────────────────────────────
हुनरमंद कारीगरों के लिए एक पायलट।                              हिन्दी / English
```

---

### Page 1: `/` — Homepage

*Preserves every `page.test.tsx` contract: exact `landing.title` `h1`, hero links `/login/` and `/verify/`, `figure` with `landing.card.caption` showing counts only + `landing.card.example` + `landing.card.countsOnly`, three unnumbered role `<article>` blocks (`worker`, `mentor`, `customer` respecting `NEXT_PUBLIC_MARKETPLACE_ENABLED` and `NEXT_PUBLIC_PASSPORT_ENABLED`), trust `<dl>` respecting `passportsEnabled()`, signed-in user redirect, customer staying on `/`, and offline unknown-path redirect.*

**Wireframe — Desktop (1440px):**
```
+-----------------------------------------------------------------------------+
| [SiteHeader]                                                                |
+-----------------------------------------------------------------------------+
| FULL-BLEED PHOTO/SLATE HERO (min-h-[82svh], warm slate scrim on right half) |
|                                                                             |
|  [H1 Display 88px, tight]               +------------------------------+    |
|  अच्छे काम का सबूत,                       |  === [lanyard slot] ===      |    |
|  आपकी जेब में                            |  [YELLOW BAND] नमूना          |    |
|                                         |  हुनर पासपोर्ट                |    |
|  [lead / leadLater copy]                |  --------------------------  |    |
|                                         |  सुनीता वर्मा (3D tilt+flip) |    |
|  [Primary Yellow: लॉग इन करें]           |  घरेलू वायरिंग    12   3     |    |
|  [Secondary Outline: पासपोर्ट जाँचें]     |  प्लंबिंग          5   2     |    |
|                                         |  - - - - - - - - - - - - -   |    |
|  [SealIcon] पासपोर्ट पायलट के बाद...     |  [✓] हुनरसेतु डिजिटल हस्ताक्षर|    |
|                                         |  [Toggle: QR कोड देखें]      |    |
|                                         +------------------------------+    |
+-----------------------------------------------------------------------------+
| RULER EDGE TRANSITION                                                       |
| BAND 2 — FULL-BLEED EDITORIAL PHOTO STRIP (Trades Strip, horizontal bleed)  |
|  Asymmetric 7/5 split: tight macro crop of hands & wiring photo (left,      |
|  bleeding to viewport edge) + editorial statement & links to /how-it-works/ |
|  and trade index (बिजली · प्लंबिंग · राजमिस्त्री · बढ़ई · पेंटर · सफाई)      |
+-----------------------------------------------------------------------------+
| BAND 3 — "यह आपके लिए कैसे काम करता है" (3 unnumbered role columns w/rules)  |
|  [HelmetIcon] कामगारों के लिए | [ChecklistIcon] मेंटरों के लिए | [HouseIcon] ग्राहक |
|  body + link /workers/ +      | body + link /mentors/ +        | body/bodyLater +   |
|  /login/                      | /login/#mentor                 | afterPilot badge   |
+-----------------------------------------------------------------------------+
| BAND 4 — DARK SLATE (#22303F): INTERACTIVE VERIFY DEMO ("खुद जाँचकर देखें")|
|  Left: Brief explanation + "उदाहरण — ब्राउज़र में असली Ed25519 जाँच, कोई     |
|  नेटवर्क कॉल नहीं" + editable count inputs (घरेलू वायरिंग [12] / प्लंबिंग [5])|
|  + [Primary: यह पासपोर्ट जाँचें] + [Quiet: रीसेट]                             |
|  Right: Stamped live verification sheet animating 3 steps -> Genuine / Alert|
+-----------------------------------------------------------------------------+
| BAND 5 — TRUST LEDGER ("पासपोर्ट क्या बताएगा, और क्या नहीं")                  |
|  Left sticky column: Heading + pilot note + /about/ & /faq/ links           |
|  Right <dl> hairline rows:                                                  |
|   - साइन किया हुआ | गिनती, कोई ग्रेड नहीं | कौन देखे, यह कामगार चुनता है | कमज़ोर नेटवर्क |
+-----------------------------------------------------------------------------+
| BAND 6 — QUIET CLOSING ACTION (Full-width limewash w/ top ruler)            |
|  Large headline + [लॉग इन करें] [कैसे काम करता है देखें]                     |
+-----------------------------------------------------------------------------+
| [SiteFooter]                                                                |
+-----------------------------------------------------------------------------+
```

**Wireframe — Mobile (390px):**
Single-column stack: Header → Hero headline & two 48px full-width buttons → 3D/flippable example Passport card on dark slate edge-to-edge mat → Cropped trade photo + trade list → 3 hairline-separated role rows (unnumbered) → Dark interactive Verify demo (inputs stacked cleanly, result right beneath) → Trust `<dl>` rows → Closing CTA → Footer.

---

### Page 2: `/how-it-works/` — Scroll-Storytelling Walkthrough

**Core experience:** One worker job travels from site photo to verified scan across 4 pinned narrative chapters (note: non-heading numeric markers `01–04` sit cleanly inside the ruler rail, never confusing screen-reader headings).

```
[Compact Hero]
  H1: एक काम से साइन किए पासपोर्ट तक
  Sub: फ़ोटो, जाँच, हस्ताक्षर और स्कैन — बिना झूठे दावों के।
  Note pill (subtle rule border): पासपोर्ट और ग्राहक जाँच पायलट के बाद शुरू होंगे।

[Pinned Split Scroll Story (Desktop 1024px+)]
  Left Sticky Visual Stage (55%):         Right Scrolling Chapters (45%):
  ┌─────────────────────────────────┐     |
  │  Crossfading Stage (aspect 4/5) │     ● Chapter A: कामगार फ़ोटो लेता है
  │  - Stage A: Worker hands photo  │     │ (ऑफ़लाइन भी; फ़ोन पर सुरक्षित कतार)
  │    + offline queue badge        │     |
  │  - Stage B: Mentor photo review │     ○ Chapter B: मेंटर जाँच-सूची देखता है
  │    + hairline checklist overlay │     │ (दूसरा आकलनकर्ता व ऑडिट भी)
  │  - Stage C: Passport assembles  │     ○ Chapter C: पासपोर्ट बनता व साइन होता है
  │    (band → counts → seal stamp) │     │ (Ed25519 हस्ताक्षर, सिर्फ़ गिनती)
  │  - Stage D: Phone scans QR code │     ○ Chapter D: कोई भी अपने फ़ोन पर जाँचे
  │    → Genuine / Not current rule │     │ (ऑफ़लाइन सीमा व "अब मान्य नहीं" सच)
  └─────────────────────────────────┘     (vertical yellow progress line: scaleY)

[Comparison Band: "स्कोर और पासपोर्ट — दोनों अलग हैं"]
  Two asymmetric columns on hairline border:
  - शोध स्कोर (प्रयोगात्मक — प्रमाणपत्र नहीं)
  - हुनर पासपोर्ट (सिर्फ़ गिनती, नाम, तारीख, हस्ताक्षर)

[Closing CTA] -> /workers/, /mentors/, /login/
```
*Mobile:* Top sticky ruler progress line (`scaleX`), each chapter renders its own `aspect-[4/3]` photo/object plate immediately above its text (no pinned traps on 360px).

---

### Page 3: `/workers/` — For Workers (कामगारों के लिए)

Hindi-first warmth, zero jargon, built around the real realities of cheap Android phones, weak signal, and worker dignity.

```
[Full-bleed Photo Hero (tight portrait crop of worker hands + tools, dark scrim left)]
  H1: आपका काम बोलता है
  Lead: फ़ोटो सहेजें, इंटरनेट न हो तब भी। काम पूरा, तो सबूत पक्का।
  [Primary: कामगार के रूप में लॉग इन करें]

[Band 2 — Weak-Signal Reality (Asymmetric 5/7 split)]
  Left: Offline phone illustration frame (CSS/SVG phone bezel with tiny JPEG
        queue rows — waiting → sent, zero fake metrics)
  Right: Plain Hindi/English copy on offline outbox, compressed photos, 6-digit PIN

[Band 3 — Trades Strip (Editorial Photo Mosaic — 2 large + 4 tight crops, NOT uniform cards)]
  घरेलू वायरिंग (Electrician) · प्लंबिंग (Plumber) · राजमिस्त्री (Mason)
  बढ़ई (Carpenter) · पेंटर (Painter) · सफाई (Cleaner)

[Band 4 — Dark Slate: Privacy & Control Promise]
  - नाम और गिनती — फ़ोटो या फ़ोन नंबर कभी पासपोर्ट पर नहीं
  - किसे दिखाएँ, यह आपकी मर्ज़ी (पर दिखाया गया आगे शेयर हो सकता है — सच बोलना)
  - कभी भी "अब मान्य नहीं" कर सकते हैं / सहमति वापस लेने का अधिकार

[Band 5 — Honest Limits + CTA]
  Experimental score note + [लॉग इन करें] [सवाल देखें]
```

---

### Page 4: `/mentors/` — For Mentors (मेंटरों के लिए)

Craft-focused, calm, rigorous — speaks to senior tradespeople checking juniors' work.

```
[Split Editorial Hero (Limewash left, vertical mentor/inspection photo plate right)]
  H1: तजुर्बे की नज़र से जाँच
  Lead: फ़ोटो देखें, तय जाँच-सूची पर परखें, और अगली बार बेहतर काम की सलाह दें।
  [Primary: मेंटर के रूप में लॉग इन करें]

[Band 2 — Interactive Sample Checklist Preview]
  A realistic ruled task checklist (non-network, read-only example labeled नमूना)
  showing: decision toggles (मंज़ूर / और सबूत माँगें / नामंज़ूर), 1–5 quality &
  confidence meaning, comment requirement.

[Band 3 — Fairness & Two-Rater Design (Ruled Ledger)]
  - दूसरा आकलनकर्ता और ऑडिट जाँच (निष्पक्षता के लिए)
  - मेंटर झुकाव सुधार (research note: ratings adjusted statistically, human review)
  - कामगार के लिए सहायता से फ़ोटो (assisted capture, own-capture check prevented)

[Band 4 — Photo Plate + Closing CTA] -> /login/#mentor, /how-it-works/
```

---

### Page 5: `/customers/` — For Customers (ग्राहकों के लिए) — & Employers Note

Completely honest about pilot status: **booking is closed during the pilot**, **passports roll out later in the pilot**.

```
[Editorial Hero (Slate band w/ warm doorway/home-repair photo crop right)]
  H1: भरोसा किसी की बातों पर नहीं, जाँचे गए काम पर
  Lead: काम देने से पहले QR स्कैन करके देखें कि पासपोर्ट असली है या नहीं।
  Honest notice bar: हुनरसेतु से कामगार बुक करना पायलट के बाद शुरू होगा।

[Band 2 — Interactive Verify Demo (reuses VerifyPassportDemo island)]
  Same live offline Ed25519 example check: Genuine vs. edited count -> Not genuine.

[Band 3 — Reading a Passport Correctly (Ruled Comparison Table)]
  What it DOES tell you  |  What it DOES NOT tell you
  - असली हस्ताक्षर है    |  - यह सरकारी या औपचारिक प्रमाणपत्र नहीं है
  - कितने काम जाँचे गए   |  - कोई लेवल या स्कोर नहीं दिखाता
  - कितने मेंटरों ने जाँचा |  - आगे की हर स्थिति के लिए ताज़ा इंटरनेट जाँच चाहिए

[Band 4 — For Future Employers (Quiet editorial note)]
  Short honest paragraph: bulk employer tools and hiring come later, after the
  pilot validates the evidence process. Zero fake employer logos.
```

---

### Page 6: `/about/` — About & Research Pilot

Transparent, grounded, academic-respectful — zero fabricated team stats, quotes, or partners.

```
[Large Typographic Hero (No photo overload — big limewash sheet w/ top ruler)]
  H1: हुनरसेतु एक शोध पायलट है
  Lead: भारत के असंगठित क्षेत्र के कुशल कारीगरों के काम का ईमानदार सबूत तैयार करने की कोशिश।

[Band 2 — Full-bleed Documentary Photo Banner (wide 21:9 craft scene)]

[Band 3 — What Is Live Today vs. What Comes After the Pilot (Hairline Ledger)]
  Row 1: कामगार फ़ोटो, ऑफ़लाइन कतार, मेंटर जाँच — अभी पायलट में चालू
  Row 2: प्रयोगात्मक कौशल स्कोर — शोध के लिए, प्रमाणपत्र नहीं
  Row 3: साइन किया हुआ हुनर पासपोर्ट (Ed25519) — पायलट में आगे
  Row 4: ग्राहक बुकिंग और नियोक्ता सुविधाएँ — पायलट के बाद

[Band 4 — Dark Slate: Privacy & Cryptography in Plain Language]
  Three crisp columns (no boxed cards):
  - डिजिटल हस्ताक्षर (Ed25519, जाँच फ़ोन पर)
  - नाम और गिनती ही (पासपोर्ट में फ़ोटो व फ़ोन नहीं)
  - सहमति व मिटाने का अधिकार (डेटा वापस लेने का स्पष्ट रास्ता)

[Band 5 — Experimental Label Callout]
  Verbatim: "प्रयोगात्मक — यह प्रमाणपत्र नहीं है" / "Experimental — not a certification"
  Links to /how-it-works/, /faq/, /login/
```

---

### Page 7: `/faq/` — Frequently Asked Questions

Fast, zero-clutter, native `<details>`/`<summary>` semantics so it works cleanly even without JS, enhanced with smooth transitions when motion is allowed.

```
[Compact Hero]
  H1: आम सवाल
  Lead: पासपोर्ट, निजता, कमज़ोर इंटरनेट और पायलट से जुड़े सीधे जवाब।

[Two-column desktop layout (30% sticky anchor index / 70% ruled <details> groups)]
  Group 1: हुनर पासपोर्ट के बारे में (4 Q&As — incl. example vs live, expiry, "not current")
  Group 2: निजता और सहमति (4 Q&As — no photos/phone on passport, forwarding reality, revoke/delete)
  Group 3: कमज़ोर इंटरनेट और फ़ोन (3 Q&As — offline queue, cheap Androids, forgot PIN)
  Group 4: स्कोर और शोध पायलट (3 Q&As — experimental/not certificate, counts vs grades)
  Group 5: ग्राहक और नियोक्ता (2 Q&As — booking after pilot, checking without app)

[Footer CTA strip] -> /how-it-works/, /login/, /verify/
```

---

## 6. Photography Manifest (`frontend/public/photos/`)

Because `frontend/public/photos/` does not exist yet on `main`, every marketing page is designed around these **7 concrete photo slots** (target **WebP + AVIF**, compressed aggressively for fast mobile LCP and small offline footprint). All subjects should depict authentic Indian worksite craft — hands, tools, materials — without fake worker names or staged stock smiles.

| Filename (`.webp` & `.avif`) | Aspect Ratio | Max Width | Target Size (WebP) | Used On | Subject Brief |
| --- | --- | --- | --- | --- | --- |
| `hero-hands-wiring` | `16:10` / `4:5` crop | 1600 px | ≤ 95 KB | `/`, `/workers/` | Tight warm-lit close-up of an Indian electrician's hands stripping copper wire at a junction box, slate wall behind. |
| `trade-plumbing` | `4:3` | 960 px | ≤ 55 KB | `/`, `/workers/`, `/how-it-works/` | Close-up of a wrench tightening a brass valve on PVC/GI piping against limewashed concrete. |
| `trade-masonry` | `4:3` | 960 px | ≤ 55 KB | `/`, `/workers/` | Steel trowel smoothing fresh grey mortar across red brickwork; crisp side light. |
| `trade-carpentry` | `4:3` | 960 px | ≤ 55 KB | `/`, `/workers/` | Hand plane curling warm wood shavings on a timber doorframe, tape measure beside it. |
| `trade-painting` | `3:4` | 800 px | ≤ 45 KB | `/workers/` | Roller / brush applying clean limewash coat along a sharp masking-tape edge. |
| `mentor-review-phone` | `4:5` | 1000 px | ≤ 65 KB | `/how-it-works/`, `/mentors/` | Over-the-shoulder documentary frame of a senior tradesperson inspecting a work photo on an Android phone at a site. |
| `customer-verify-scan` | `16:9` | 1280 px | ≤ 70 KB | `/how-it-works/`, `/customers/`, `/about/` | Two hands near a doorway/workshop holding phones to scan a printed/screen QR code on a yellow-banded card, natural daylight. |

**Total target image budget (all 7 photos, WebP):** ≤ ~440 KB total; LCP hero photo ≤ ~95 KB with `fetchPriority="high"`, `loading="eager"`, explicit `width` and `height`. All below-the-fold images use `loading="lazy"` and `decoding="async"`.
*(Alternative if user prefers supplying fewer photos: 4 hero/story plates can carry all 7 pages cleanly with distinct crops and duotone treatments.)*

**Alt text policy:** Every photo carries concise, descriptive Hindi and English alt text in `src/i18n/messages/site/{hi,en}.json`. Purely decorative ruler edges, lanyard slots, and SVG marks use `aria-hidden="true"`.

---

## 7. Architecture & Translation Structure

```
frontend/src/
  i18n/messages/
    hi.json              (UNTOUCHED — app + existing landing strings)
    en.json              (UNTOUCHED — app + existing landing strings)
    site/
      hi.json            (NEW — public marketing strings only, matching keys)
      en.json            (NEW — public marketing strings only, matching keys)
      siteMessages.test.ts  (parity, non-empty, no-emoji, honesty check)
  components/site/
    site.css             (marketing-only tokens, fluid scale, duotone, reduced-motion)
    siteFonts.ts         (optional Bricolage Grotesque Latin display font, marketing-only)
    SiteShell.tsx        (SiteHeader + SiteFooter + MotionConfig + site i18n helper)
    SiteHeader.tsx
    SiteFooter.tsx
    SiteReveal.tsx       (LazyMotion wrapper + viewport settle)
    PassportCard3D.tsx   (3D cursor tilt + sheen + accessible QR flip)
    examplePassport.ts   (embedded example-only Ed25519 public key + signed JWS)
    VerifyPassportDemo.tsx (zero-network Ed25519 verification + tamper edit flow)
    StoryScroll.tsx      (/how-it-works/ pinned sticky chapter storytelling)
    TradePhotoPlate.tsx  (unoptimized next/image / <picture> AVIF+WebP + caption)
  app/
    page.tsx             (KEPT — redirect logic untouched; renders new HomePage)
    HomePage.tsx         (rebuilt public homepage using SiteShell + PassportCard3D + VerifyPassportDemo)
    how-it-works/page.tsx
    workers/page.tsx
    mentors/page.tsx
    customers/page.tsx
    about/page.tsx
    faq/page.tsx
```

---

## 8. Performance, Accessibility & Verification Plan

| Target | How It Is Guaranteed |
| --- | --- |
| Static export (`npm run build`) | Zero server components relying on runtime headers/cookies; `images: { unoptimized: true }` added to `next.config.ts`; no API routes. |
| App JS budget (`e2e/budget.spec.ts`) | `motion` and `site/*` messages and `Bricolage Grotesque` are **never** imported by `RootLayout`, `I18nProvider`, or any app route. App routes remain byte-for-byte unaffected. |
| Lighthouse Mobile ≥ 85 (marketing) | Single LCP photo preloaded with explicit size, AVIF/WebP, zero third-party scripts, `LazyMotion` `domAnimation` (~16 kB gz), native scroll, zero layout shift (`CLS ≈ 0`). |
| Accessibility (WCAG AA) | Semantic landmarks (`header`, `nav`, `main`, `footer`), skip-to-content link, visible `3px` focus ring (yellow on dark slate, pipe blue on light), `48px` minimum tap targets, keyboard-operable passport flip & drawer menu & FAQ `<details>`, `role="alert"` on tampered verification verdict, `prefers-reduced-motion` honoured everywhere. |
| Per-page QA loop | After each page: screenshots at `390px` and `1440px` in both **light** and **dark** modes, art-director critique + polish pass, then `npm run lint`, `npm run typecheck`, `npm test`, `npm run build`, and one atomic git commit per page on `antigravity/site`. |
| End-of-project PR | Pull request from `antigravity/site` → `main` with screenshots (light/dark, 390px/1440px) and explicit note of anything not verifiable in this environment (e.g. live backend e2e stack if unavailable). |
