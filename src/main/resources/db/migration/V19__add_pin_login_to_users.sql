-- ══════════════════════════════════════════
--  V19: phone + PIN login
-- ══════════════════════════════════════════
--
-- Workers, mentors and assessors have no email: they log in with a phone number
-- and a PIN that an admin sets. Every account still needs one of the two.
-- One ALTER per statement: H2 does not accept MySQL's comma-separated form.

ALTER TABLE users MODIFY email VARCHAR(150) NULL;
ALTER TABLE users ADD COLUMN phone VARCHAR(10) NULL;
ALTER TABLE users ADD COLUMN pin_hash VARCHAR(100) NULL;
ALTER TABLE users ADD COLUMN failed_logins INT NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN locked_until DATETIME(6) NULL;
ALTER TABLE users ADD CONSTRAINT uq_users_phone UNIQUE (phone);
ALTER TABLE users ADD CONSTRAINT chk_users_email_or_phone CHECK (email IS NOT NULL OR phone IS NOT NULL);
