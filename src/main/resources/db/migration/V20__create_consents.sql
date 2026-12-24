-- ══════════════════════════════════════════
--  HunarSetu — V20: worker consent
--  One row per consent given. Withdrawing sets withdrawn_at; consenting again
--  adds a row. "At most one active per worker" is enforced by ConsentRegistry,
--  which locks the worker's users row before it checks.
-- ══════════════════════════════════════════

CREATE TABLE consents (
    id              BIGINT      NOT NULL AUTO_INCREMENT,
    worker_user_id  BIGINT      NOT NULL,
    version         VARCHAR(40) NOT NULL,
    language        VARCHAR(2)  NOT NULL,
    method          VARCHAR(10) NOT NULL,
    witness_user_id BIGINT      NULL,
    given_at        DATETIME(6) NOT NULL,
    withdrawn_at    DATETIME(6) NULL,

    PRIMARY KEY (id),
    KEY idx_consents_worker (worker_user_id, withdrawn_at),
    CONSTRAINT fk_consents_worker FOREIGN KEY (worker_user_id) REFERENCES users (id),
    CONSTRAINT fk_consents_witness FOREIGN KEY (witness_user_id) REFERENCES users (id),
    CONSTRAINT chk_consents_language CHECK (language IN ('hi', 'en')),
    CONSTRAINT chk_consents_method CHECK (method IN ('SELF', 'WITNESSED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
