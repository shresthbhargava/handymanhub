-- ══════════════════════════════════════════
--  HunarSetu — V50: a customer's saved addresses
--  At most five per customer (checked by the service). A booking keeps its
--  own copy of the address text, so editing or deleting a saved address
--  never changes a booking already made. Only the customer reads them.
-- ══════════════════════════════════════════

CREATE TABLE customer_addresses (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    customer_id  BIGINT       NOT NULL,
    label        VARCHAR(40)  NOT NULL,
    address_text VARCHAR(300) NOT NULL,
    pincode      VARCHAR(6)   NOT NULL,
    created_at   DATETIME(6)  NOT NULL,
    updated_at   DATETIME(6)  NOT NULL,

    PRIMARY KEY (id),
    KEY idx_customer_addresses_customer (customer_id, id),
    CONSTRAINT fk_customer_addresses_customer FOREIGN KEY (customer_id) REFERENCES customers (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
