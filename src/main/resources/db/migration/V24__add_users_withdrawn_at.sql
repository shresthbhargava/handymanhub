-- ══════════════════════════════════════════
--  HunarSetu — V24: consent withdrawal erases contact details
--  A withdrawn participant keeps their users row (evidence and assessments
--  point at it) but has neither email nor phone, so V19's rule that every
--  account has one of the two now excepts them.
-- ══════════════════════════════════════════

ALTER TABLE users ADD COLUMN withdrawn_at DATETIME(6) NULL;
ALTER TABLE users DROP CONSTRAINT chk_users_email_or_phone;
ALTER TABLE users ADD CONSTRAINT chk_users_email_phone_or_withdrawn CHECK (email IS NOT NULL OR phone IS NOT NULL OR withdrawn_at IS NOT NULL);

-- The listing row stays for bookings and reviews to point at, but is public no more.
ALTER TABLE workers ADD COLUMN withdrawn_at DATETIME(6) NULL;
