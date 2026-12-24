-- ══════════════════════════════════════════
--  HunarSetu — V22: mentor assignments and assessments
--  An assignment asks one mentor to assess one evidence item. An assessment is
--  their verdict, never updated: a changed mind is a new row that names the one
--  it supersedes, and each row can be superseded once.
-- ══════════════════════════════════════════

CREATE TABLE assessment_assignments (
    id                BIGINT      NOT NULL AUTO_INCREMENT,
    evidence_id       CHAR(36)    NOT NULL,
    mentor_profile_id BIGINT      NOT NULL,
    assigned_at       DATETIME(6) NOT NULL,
    due_at            DATETIME(6) NOT NULL,
    reason            VARCHAR(12) NOT NULL,
    status            VARCHAR(10) NOT NULL,

    PRIMARY KEY (id),
    UNIQUE KEY uq_assessment_assignments_rater (evidence_id, mentor_profile_id),
    KEY idx_assessment_assignments_load (mentor_profile_id, status),
    CONSTRAINT fk_assignments_evidence FOREIGN KEY (evidence_id) REFERENCES evidence (id),
    CONSTRAINT fk_assignments_mentor FOREIGN KEY (mentor_profile_id) REFERENCES mentor_profiles (id),
    CONSTRAINT chk_assignments_reason CHECK (reason IN ('PRIMARY', 'SECOND_RATER', 'AUDIT')),
    CONSTRAINT chk_assignments_status CHECK (status IN ('OPEN', 'DONE', 'CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE assessments (
    id                 BIGINT        NOT NULL AUTO_INCREMENT,
    evidence_id        CHAR(36)      NOT NULL,
    mentor_profile_id  BIGINT        NOT NULL,
    decision           VARCHAR(12)   NOT NULL,
    rating             INT           NULL,
    confidence         INT           NOT NULL,
    rubric_scores_json TEXT          NULL,
    comment            VARCHAR(1000) NULL,
    supersedes_id      BIGINT        NULL,
    created_at         DATETIME(6)   NOT NULL,

    PRIMARY KEY (id),
    UNIQUE KEY uq_assessments_supersedes (supersedes_id),
    CONSTRAINT fk_assessments_evidence FOREIGN KEY (evidence_id) REFERENCES evidence (id),
    CONSTRAINT fk_assessments_mentor FOREIGN KEY (mentor_profile_id) REFERENCES mentor_profiles (id),
    CONSTRAINT fk_assessments_supersedes FOREIGN KEY (supersedes_id) REFERENCES assessments (id),
    CONSTRAINT chk_assessments_decision CHECK (decision IN ('APPROVED', 'REJECTED', 'NEEDS_MORE')),
    CONSTRAINT chk_assessments_rating CHECK (rating BETWEEN 1 AND 5),
    CONSTRAINT chk_assessments_confidence CHECK (confidence BETWEEN 1 AND 5)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
