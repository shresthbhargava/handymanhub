-- ══════════════════════════════════════════
--  HunarSetu — V29: when a booking was completed
--  Set when a booking becomes COMPLETED. Bookings completed before this
--  migration keep NULL: nothing recorded when they ended.
-- ══════════════════════════════════════════

ALTER TABLE bookings ADD COLUMN completed_at DATETIME(6) NULL;
