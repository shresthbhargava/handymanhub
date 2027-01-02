-- ══════════════════════════════════════════
--  HunarSetu — V35: notes on a booking between its customer and its worker
--  The only way the two talk: neither ever sees the other's phone or email.
--  sender_side says which of the two wrote it. The body is never logged or
--  audited, and admins do not read it. A message goes with its booking.
-- ══════════════════════════════════════════

CREATE TABLE booking_messages (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    booking_id     BIGINT       NOT NULL,
    sender_user_id BIGINT       NOT NULL,
    sender_side    VARCHAR(10)  NOT NULL,
    body           VARCHAR(500) NOT NULL,
    created_at     DATETIME(6)  NOT NULL,

    PRIMARY KEY (id),
    KEY idx_booking_messages_booking (booking_id, id),
    CONSTRAINT fk_booking_messages_booking FOREIGN KEY (booking_id) REFERENCES bookings (id) ON DELETE CASCADE,
    CONSTRAINT fk_booking_messages_sender FOREIGN KEY (sender_user_id) REFERENCES users (id),
    CONSTRAINT chk_booking_messages_side CHECK (sender_side IN ('CUSTOMER', 'WORKER'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
