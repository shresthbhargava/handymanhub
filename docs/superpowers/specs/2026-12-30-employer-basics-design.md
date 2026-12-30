# Employer basics: design (after the pilot)

**Status:** approved by the owner 2026-12-30, to build **after the pilot produces data**. Building it earlier is a failure by the platform spec's own anti-goal (§1: "Employer and hiring features get built before the pilot produces data").

**Parent spec:** `2026-12-24-hunarsetu-platform-design.md`, §2 (the EMPLOYER role) and §8 (Phase 5). This design replaces Phase 5's "shortlist by verified level" with evidence counts, for the reason given under Approaches.

## Intent
Employers in the pilot district can hire workers on the strength of mentor-assessed evidence of real work. Workers stay in control: an employer sees a worker only when that worker applies to their job and agrees to share.

Phase 5's exit criterion stands: one real employer uses it in the pilot district.

## Goals
- An admin creates employer accounts.
- An employer posts a job: a trade, the tasks it needs, and a minimum count of mentor-assessed evidence items for each task.
- Workers see open jobs in their trade and apply. Applying asks for consent to share their evidence counts with that one employer.
- The employer sees only their applicants: each applicant's counts and whether they meet the job's minimums. The employer can mark interest.
- The worker accepts or declines that interest. Only after the worker accepts does the employer see the worker's phone number.

## Non-goals
- Search or browsing across all workers. That needs its own consent version; it was deferred as T4.
- In-app chat or payments (spec §9).
- Employer self-registration.

## Anti-goals (failure even if it works)
- **The experimental score, or a level derived from it, is shown to an employer or used to rank or filter workers.** The score is not validated, and a hiring filter would present it as a certification (spec §1).
- **An employer learns about a worker who did not apply,** or keeps seeing them after the worker withdraws the application or their consent.
- **A worker's phone number reaches an employer** before the worker accepts that employer's interest.

## Constraints
- **Pilot switch.** Everything sits behind `app.employers.enabled`: true by default, false in `application-pilot.yml`, pinned like the other switches.
- **Consent.** Workers need active platform consent, and a consent version whose text covers sharing with employers. The owner gets that from ethics first.
- **Safety-capped trades are hidden,** as on the passport. A capped trade counts as zero for matching, and its counts are never shown.
- **Withdrawing platform consent** withdraws every open application and hides the worker from every employer.
- **The usual rules apply:** module boundaries (`ModularityTest`), a new migration only, no 500 on any conflict, and the audit never stores a worker id (pseudonym only).

## Approaches
1. **Applications with consent per application** (chosen). The worker decides who sees them, one employer at a time. It reuses the counts the passport already computes, and needs no search consent.
2. **Employer search across all workers.** Rejected. It needs a search consent version (deferred T4), and it exposes workers who never asked to be found.
3. **Shortlist by skill level, as the spec's Phase 5 says.** Rejected. It turns the unvalidated score into a hiring filter, which the anti-goal forbids, and it contradicts the owner's ruling that passports show counts only.

**Contact.** The phone number is revealed when the worker accepts. Admin-brokered introductions were rejected: they make the coordinator a bottleneck for every hire.

## Decisions made in design (builder's calls, open to the owner)
- **How employers log in:** with phone and PIN, created by an admin, using the same login and lockout as mentors. Employer accounts are few, and this reuses tested code.
- **One role per user** (spec §2). An employer is a new `User.Role.EMPLOYER`.
- **What the employer sees:** counts per task, and the number of distinct approving mentors per trade. This is more detail than the passport's per-trade counts, so the consent text must name it.
- **Job lifecycle:** OPEN, then CLOSED. Applications close with the job.
- **Application lifecycle:** APPLIED, then INTERESTED (the employer marks it), then ACCEPTED or DECLINED (the worker answers). WITHDRAWN is possible from any open state.
