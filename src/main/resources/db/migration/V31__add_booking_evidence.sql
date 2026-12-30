-- ══════════════════════════════════════════
--  HunarSetu — V31: a completed booking becomes evidence (spec 4.7)
--  An admin links a marketplace skill to a catalogue trade. A booking has at
--  most one evidence item, and the worker's word that the customer agreed to
--  the photos is timed by the server.
-- ══════════════════════════════════════════

ALTER TABLE skills ADD COLUMN trade_id BIGINT NULL;
ALTER TABLE skills ADD CONSTRAINT fk_skills_trade FOREIGN KEY (trade_id) REFERENCES trades (id);

ALTER TABLE evidence ADD COLUMN customer_photo_permission_at DATETIME(6) NULL;
ALTER TABLE evidence ADD CONSTRAINT uq_evidence_booking UNIQUE (booking_id);
ALTER TABLE evidence ADD CONSTRAINT fk_evidence_booking FOREIGN KEY (booking_id) REFERENCES bookings (id);
