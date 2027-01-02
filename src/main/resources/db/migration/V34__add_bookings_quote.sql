-- ══════════════════════════════════════════
--  HunarSetu — V34: the price quoted when a booking was made
--  The worker's daily rate at that moment and rate × days, computed by the
--  server. Paid in cash to the worker; HunarSetu takes no payment. A later
--  change of the worker's rate leaves these as they were. NULL when the worker
--  had no rate, for contractor bookings, and for bookings made before this.
-- ══════════════════════════════════════════

ALTER TABLE bookings ADD COLUMN quoted_daily_rate DECIMAL(10,2) NULL;
ALTER TABLE bookings ADD COLUMN quoted_total DECIMAL(12,2) NULL;
