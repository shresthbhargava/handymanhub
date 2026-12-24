-- ══════════════════════════════════════════
--  V15: customers.phone becomes optional
-- ══════════════════════════════════════════
--
-- Self-registration (POST /api/v1/auth/register) creates a Customer profile
-- from name + email only. V5 declared phone NOT NULL, so every registration
-- failed with a 500 on a Flyway-managed MySQL schema. The JPA entity already
-- treats phone as optional; this aligns the schema with it.
--
-- uq_customers_phone stays: MySQL unique indexes allow multiple NULLs.

ALTER TABLE customers MODIFY phone VARCHAR(15) NULL;
