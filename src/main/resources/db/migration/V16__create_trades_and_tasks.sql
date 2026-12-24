-- ══════════════════════════════════════════
--  HunarSetu — V16: trade and task catalogue
--  Each task is a unit of work a mentor can assess. difficulty (1–5) becomes
--  the base weight of the competency score. nos_code (the NSQF National
--  Occupational Standard) and rubric_json are filled in with the pilot mentors.
-- ══════════════════════════════════════════

CREATE TABLE trades (
    id      BIGINT       NOT NULL AUTO_INCREMENT,
    code    VARCHAR(40)  NOT NULL,
    name_en VARCHAR(100) NOT NULL,
    name_hi VARCHAR(100) NOT NULL,

    PRIMARY KEY (id),
    UNIQUE KEY uq_trades_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE tasks (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    trade_id        BIGINT       NOT NULL,
    code            VARCHAR(60)  NOT NULL,
    name_en         VARCHAR(150) NOT NULL,
    name_hi         VARCHAR(150) NOT NULL,
    difficulty      INT          NOT NULL,
    nos_code        VARCHAR(30)  NULL,
    rubric_json     TEXT         NULL,
    safety_critical BOOLEAN      NOT NULL DEFAULT FALSE,

    PRIMARY KEY (id),
    UNIQUE KEY uq_tasks_code (code),
    CONSTRAINT fk_tasks_trade FOREIGN KEY (trade_id) REFERENCES trades (id),
    CONSTRAINT chk_tasks_difficulty CHECK (difficulty BETWEEN 1 AND 5)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Pilot trade (one trade, one district). Tasks from the Phase-I demo catalogue;
-- the Hindi names are a first draft for the pilot mentors to correct.
INSERT INTO trades (code, name_en, name_hi) VALUES
    ('ELECTRICIAN', 'Electrician', 'बिजली मिस्त्री');

INSERT INTO tasks (trade_id, code, name_en, name_hi, difficulty, safety_critical) VALUES
    ((SELECT id FROM trades WHERE code = 'ELECTRICIAN'), 'ELEC_CEILING_FAN',
        'Install ceiling fan with regulator', 'रेगुलेटर के साथ छत का पंखा लगाना', 3, FALSE),
    ((SELECT id FROM trades WHERE code = 'ELECTRICIAN'), 'ELEC_MCB_REPLACE',
        'Diagnose and replace a faulty MCB', 'खराब MCB की जाँच करके बदलना', 4, TRUE);
