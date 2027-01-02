-- ══════════════════════════════════════════
--  HunarSetu — V33: who cancelled a booking
--  WORKER when the worker declined the request, CUSTOMER when the customer
--  cancelled it, ADMIN when an admin did. Bookings cancelled before this keep NULL.
-- ══════════════════════════════════════════

ALTER TABLE bookings ADD COLUMN cancelled_by VARCHAR(20) NULL;
