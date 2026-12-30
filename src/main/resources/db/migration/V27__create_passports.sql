-- ══════════════════════════════════════════
--  HunarSetu — V27: skill passports (spec 5.5)
--  One row per passport issued. The token itself is not stored: it is signed,
--  so the row only says whether that passport is still current. ended_at and
--  end_reason are set together: SUPERSEDED (a newer one was issued), REVOKED
--  (the worker revoked it) or WITHDRAWN (the worker withdrew from the pilot;
--  worker_profile_id is then set to null).
-- ══════════════════════════════════════════

CREATE TABLE passports (
    -- base64url: case matters, so a binary collation (the table default,
    -- utf8mb4_unicode_ci, would match a pid that differs only in case).
    pid               CHAR(22)    CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    worker_profile_id BIGINT      NULL,
    kid               CHAR(8)     CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    issued_at         DATETIME(6) NOT NULL,
    expires_at        DATETIME(6) NOT NULL,
    ended_at          DATETIME(6) NULL,
    end_reason        VARCHAR(10) NULL,

    PRIMARY KEY (pid),
    KEY idx_passports_worker (worker_profile_id, ended_at),
    CONSTRAINT fk_passports_worker FOREIGN KEY (worker_profile_id) REFERENCES worker_profiles (id),
    CONSTRAINT chk_passports_end_reason CHECK (end_reason IN ('SUPERSEDED', 'REVOKED', 'WITHDRAWN')),
    CONSTRAINT chk_passports_ended CHECK ((ended_at IS NULL) = (end_reason IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
