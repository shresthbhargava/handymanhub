-- ══════════════════════════════════════════
--  HunarSetu — V23: blinded practical tests
--  An independent assessor's score of a worker on a task, used by the pilot to
--  validate the VCI score. Never shown to the worker, mentors or customers.
-- ══════════════════════════════════════════

CREATE TABLE practical_tests (
    id                BIGINT        NOT NULL AUTO_INCREMENT,
    worker_profile_id BIGINT        NOT NULL,
    task_id           BIGINT        NOT NULL,
    assessor_user_id  BIGINT        NOT NULL,
    score             INT           NOT NULL,
    conducted_at      DATETIME(6)   NOT NULL,
    notes             VARCHAR(1000) NULL,
    created_at        DATETIME(6)   NOT NULL,

    PRIMARY KEY (id),
    KEY idx_practical_tests_worker (worker_profile_id),
    CONSTRAINT fk_practical_tests_worker FOREIGN KEY (worker_profile_id) REFERENCES worker_profiles (id),
    CONSTRAINT fk_practical_tests_task FOREIGN KEY (task_id) REFERENCES tasks (id),
    CONSTRAINT fk_practical_tests_assessor FOREIGN KEY (assessor_user_id) REFERENCES users (id),
    CONSTRAINT chk_practical_tests_score CHECK (score BETWEEN 0 AND 100)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
