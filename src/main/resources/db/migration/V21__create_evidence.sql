-- ══════════════════════════════════════════
--  HunarSetu — V21: evidence and its photos
--  The id is a UUID the phone generates, so that a retried upload finds the row
--  it already created. device_captured_at is what the phone's clock said and is
--  only for display; server_received_at is the time that counts.
-- ══════════════════════════════════════════

CREATE TABLE evidence (
    id                  CHAR(36)     NOT NULL,
    worker_profile_id   BIGINT       NOT NULL,
    task_id             BIGINT       NOT NULL,
    booking_id          BIGINT       NULL,
    capture_mode        VARCHAR(10)  NOT NULL,
    captured_by_user_id BIGINT       NOT NULL,
    device_captured_at  DATETIME(6)  NULL,
    server_received_at  DATETIME(6)  NOT NULL,
    submitted_at        DATETIME(6)  NULL,
    note                VARCHAR(500) NULL,
    status              VARCHAR(10)  NOT NULL,
    duplicate_media     BOOLEAN      NOT NULL DEFAULT FALSE,
    version             INT          NOT NULL,

    PRIMARY KEY (id),
    CONSTRAINT fk_evidence_worker_profile FOREIGN KEY (worker_profile_id) REFERENCES worker_profiles (id),
    CONSTRAINT fk_evidence_task FOREIGN KEY (task_id) REFERENCES tasks (id),
    CONSTRAINT fk_evidence_capturer FOREIGN KEY (captured_by_user_id) REFERENCES users (id),
    CONSTRAINT chk_evidence_capture_mode CHECK (capture_mode IN ('SELF', 'ASSISTED')),
    CONSTRAINT chk_evidence_status CHECK (status IN ('DRAFT', 'SUBMITTED', 'WITHDRAWN'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE evidence_media (
    id          CHAR(36)     NOT NULL,
    evidence_id CHAR(36)     NOT NULL,
    object_key  VARCHAR(200) NOT NULL,
    sha256      CHAR(64)     NULL,
    mime        VARCHAR(20)  NOT NULL,
    bytes       INT          NOT NULL,
    width       INT          NULL,
    height      INT          NULL,
    status      VARCHAR(10)  NOT NULL,
    created_at  DATETIME(6)  NOT NULL,

    PRIMARY KEY (id),
    UNIQUE KEY uq_evidence_media_object_key (object_key),
    UNIQUE KEY uq_evidence_media_sha256 (evidence_id, sha256),
    CONSTRAINT fk_evidence_media_evidence FOREIGN KEY (evidence_id) REFERENCES evidence (id),
    CONSTRAINT chk_evidence_media_status CHECK (status IN ('PENDING', 'VERIFIED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
