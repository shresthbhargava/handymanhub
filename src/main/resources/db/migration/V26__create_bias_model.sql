-- ══════════════════════════════════════════
--  HunarSetu — V26: the mentor bias model (spec §4.6)
--  One row per run, recomputed nightly or by an admin, including runs that
--  found no co-rated item; the current model is the run with the highest id.
--  A run and its mentor rows are written in one transaction and never updated.
--  Scores read leniency and shrunk from here, so DECIMAL(6,4) is their exact
--  precision.
-- ══════════════════════════════════════════

CREATE TABLE bias_model_runs (
    id            BIGINT      NOT NULL AUTO_INCREMENT,
    model_version VARCHAR(32) NOT NULL,
    computed_at   DATETIME(6) NOT NULL,
    items_used    INT         NOT NULL,

    PRIMARY KEY (id),
    CONSTRAINT chk_bias_model_runs_items CHECK (items_used >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE mentor_leniency (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    run_id            BIGINT       NOT NULL,
    mentor_profile_id BIGINT       NOT NULL,
    leniency          DECIMAL(6,4) NOT NULL,
    co_rated_items    INT          NOT NULL,
    shrunk            DECIMAL(6,4) NOT NULL,

    PRIMARY KEY (id),
    UNIQUE KEY uq_mentor_leniency_run_mentor (run_id, mentor_profile_id),
    CONSTRAINT fk_mentor_leniency_run FOREIGN KEY (run_id) REFERENCES bias_model_runs (id),
    CONSTRAINT fk_mentor_leniency_mentor FOREIGN KEY (mentor_profile_id) REFERENCES mentor_profiles (id),
    CONSTRAINT chk_mentor_leniency_items CHECK (co_rated_items >= 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
