-- ══════════════════════════════════════════
--  HunarSetu — V30: when a booking was cancelled
--  With completed_at (V29), it dates the end of a job: a worker's list keeps a
--  finished one for 30 days. Bookings cancelled before this keep NULL.
-- ══════════════════════════════════════════

ALTER TABLE bookings ADD COLUMN cancelled_at DATETIME(6) NULL;
