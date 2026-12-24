-- ══════════════════════════════════════════
--  HunarSetu — V17: worker and mentor profiles
--  Links a WORKER login to its marketplace listing (workers) and a MENTOR
--  login to the trade they assess, by foreign key. Replaces matching by email.
-- ══════════════════════════════════════════

CREATE TABLE mentor_profiles (
    id               BIGINT      NOT NULL AUTO_INCREMENT,
    user_id          BIGINT      NOT NULL,
    trade_id         BIGINT      NOT NULL,
    years_experience INT         NOT NULL,
    created_at       DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    PRIMARY KEY (id),
    UNIQUE KEY uq_mentor_profiles_user (user_id),
    CONSTRAINT fk_mentor_profiles_user  FOREIGN KEY (user_id)  REFERENCES users (id),
    CONSTRAINT fk_mentor_profiles_trade FOREIGN KEY (trade_id) REFERENCES trades (id),
    CONSTRAINT chk_mentor_profiles_years CHECK (years_experience >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE worker_profiles (
    id                    BIGINT      NOT NULL AUTO_INCREMENT,
    user_id               BIGINT      NOT NULL,
    worker_id             BIGINT      NOT NULL,
    supervising_mentor_id BIGINT      NULL,
    district              VARCHAR(80) NOT NULL,
    preferred_language    VARCHAR(5)  NOT NULL DEFAULT 'hi',
    created_at            DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    PRIMARY KEY (id),
    UNIQUE KEY uq_worker_profiles_user (user_id),
    UNIQUE KEY uq_worker_profiles_worker (worker_id),
    CONSTRAINT fk_worker_profiles_user   FOREIGN KEY (user_id)   REFERENCES users (id),
    CONSTRAINT fk_worker_profiles_worker FOREIGN KEY (worker_id) REFERENCES workers (id),
    CONSTRAINT fk_worker_profiles_mentor FOREIGN KEY (supervising_mentor_id) REFERENCES mentor_profiles (id),
    CONSTRAINT chk_worker_profiles_language CHECK (preferred_language IN ('hi', 'en'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
