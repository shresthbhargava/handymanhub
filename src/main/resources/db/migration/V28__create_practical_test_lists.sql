-- ══════════════════════════════════════════
--  HunarSetu — V28: versioned practical-test lists
--  The tasks every worker in a trade is tested on (analysis/README.md, "Practical-
--  test task selection"). A trade has at most one draft (frozen_at NULL); a
--  frozen list never changes, and the trade's current list is its highest frozen
--  version. Each practical test names the list it was recorded under.
-- ══════════════════════════════════════════

CREATE TABLE practical_test_lists (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    trade_id   BIGINT      NOT NULL,
    version    INT         NOT NULL,
    created_at DATETIME(6) NOT NULL,
    created_by BIGINT      NOT NULL,
    frozen_at  DATETIME(6) NULL,
    frozen_by  BIGINT      NULL,

    PRIMARY KEY (id),
    -- Two drafts created at once both take max(version) + 1: one of them fails here.
    UNIQUE KEY uq_practical_test_lists_trade_version (trade_id, version),
    CONSTRAINT fk_practical_test_lists_trade FOREIGN KEY (trade_id) REFERENCES trades (id),
    CONSTRAINT fk_practical_test_lists_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT fk_practical_test_lists_frozen_by FOREIGN KEY (frozen_by) REFERENCES users (id),
    CONSTRAINT chk_practical_test_lists_version CHECK (version >= 1),
    CONSTRAINT chk_practical_test_lists_frozen CHECK ((frozen_at IS NULL) = (frozen_by IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE practical_test_list_tasks (
    list_id BIGINT NOT NULL,
    task_id BIGINT NOT NULL,

    PRIMARY KEY (list_id, task_id),
    KEY idx_practical_test_list_tasks_task (task_id),
    CONSTRAINT fk_practical_test_list_tasks_list FOREIGN KEY (list_id) REFERENCES practical_test_lists (id),
    CONSTRAINT fk_practical_test_list_tasks_task FOREIGN KEY (task_id) REFERENCES tasks (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Nullable so that dev and demo databases that already hold tests still migrate.
-- The app refuses to record a test without a list.
ALTER TABLE practical_tests ADD COLUMN list_id BIGINT NULL;
ALTER TABLE practical_tests ADD CONSTRAINT fk_practical_tests_list
    FOREIGN KEY (list_id) REFERENCES practical_test_lists (id);
