-- ══════════════════════════════════════════
--  HunarSetu — V18: audit log
--  Insert-only: rows are never updated or deleted. A WORKER actor is stored
--  only as an HMAC pseudonym, so a withdrawal needs no rewrite here.
--  No foreign key to users, for the same reason.
-- ══════════════════════════════════════════

CREATE TABLE audit_events (
    id              BIGINT      NOT NULL AUTO_INCREMENT,
    at              DATETIME(6) NOT NULL,
    actor_user_id   BIGINT      NULL,
    actor_role      VARCHAR(20) NOT NULL,
    actor_pseudonym CHAR(64)    NULL,
    action          VARCHAR(60) NOT NULL,
    entity_type     VARCHAR(40) NOT NULL,
    entity_id       VARCHAR(64) NOT NULL,
    details_json    TEXT        NULL,

    PRIMARY KEY (id),
    KEY idx_audit_events_entity (entity_type, entity_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
