-- ══════════════════════════════════════════
--  HunarSetu — V25: record when an item wanted a second rater
--  Set on the PRIMARY assignment when the item is supervised or was sampled
--  for audit (spec §4.3 rule 4). With no other mentor eligible, the item then
--  has one rater although it wanted two, which the weekly report flags. The
--  audit sample was not stored before, so rows written earlier stay FALSE.
-- ══════════════════════════════════════════

ALTER TABLE assessment_assignments ADD COLUMN second_rater_wanted BOOLEAN NOT NULL DEFAULT FALSE;
