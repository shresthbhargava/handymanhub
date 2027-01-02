-- ══════════════════════════════════════════
--  HunarSetu — V51: problems a customer reports
--  Read by the customer who sent it and by admins. The description is never
--  logged or audited: a status change is audited with the two statuses only.
--  booking_id is optional; a report stays if its booking is deleted.
-- ══════════════════════════════════════════

CREATE TABLE problem_reports (
    id           BIGINT        NOT NULL AUTO_INCREMENT,
    customer_id  BIGINT        NOT NULL,
    booking_id   BIGINT        NULL,
    category     VARCHAR(20)   NOT NULL,
    description  VARCHAR(1000) NOT NULL,
    status       VARCHAR(10)   NOT NULL,
    created_at   DATETIME(6)   NOT NULL,
    updated_at   DATETIME(6)   NOT NULL,

    PRIMARY KEY (id),
    KEY idx_problem_reports_customer (customer_id, id),
    KEY idx_problem_reports_status (status, id),
    CONSTRAINT fk_problem_reports_customer FOREIGN KEY (customer_id) REFERENCES customers (id) ON DELETE CASCADE,
    CONSTRAINT fk_problem_reports_booking FOREIGN KEY (booking_id) REFERENCES bookings (id) ON DELETE SET NULL,
    CONSTRAINT chk_problem_reports_status CHECK (status IN ('OPEN', 'REVIEWING', 'RESOLVED')),
    CONSTRAINT chk_problem_reports_category CHECK (category IN
        ('NO_SHOW', 'QUALITY', 'BEHAVIOUR', 'PAYMENT', 'APP', 'OTHER'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
