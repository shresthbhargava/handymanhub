-- ══════════════════════════════════════════
--  HunarSetu — V45: the detailed customer rating, and hiding a review
--  Four 1-5 parts beside the overall rating. Reviews written before this keep
--  them NULL: they were never asked, and averages skip a NULL.
--  One review per booking stays as V13 made it (uk_review_booking).
--  hidden_at / hidden_by: an admin hid an abusive review. It then counts in no
--  average and shows in no list but the admin's. Its text is kept as it was.
--  A customer rating is never mixed into the mentor-verified skill scores.
-- ══════════════════════════════════════════

ALTER TABLE reviews ADD COLUMN punctuality INT NULL;
ALTER TABLE reviews ADD COLUMN work_quality INT NULL;
ALTER TABLE reviews ADD COLUMN behaviour INT NULL;
ALTER TABLE reviews ADD COLUMN cleanliness INT NULL;
ALTER TABLE reviews ADD COLUMN hidden_at DATETIME(6) NULL;
ALTER TABLE reviews ADD COLUMN hidden_by BIGINT NULL;

ALTER TABLE reviews ADD CONSTRAINT chk_review_punctuality CHECK (punctuality IS NULL OR punctuality BETWEEN 1 AND 5);
ALTER TABLE reviews ADD CONSTRAINT chk_review_work_quality CHECK (work_quality IS NULL OR work_quality BETWEEN 1 AND 5);
ALTER TABLE reviews ADD CONSTRAINT chk_review_behaviour CHECK (behaviour IS NULL OR behaviour BETWEEN 1 AND 5);
ALTER TABLE reviews ADD CONSTRAINT chk_review_cleanliness CHECK (cleanliness IS NULL OR cleanliness BETWEEN 1 AND 5);

-- The lists: a worker's shown reviews, newest first.
CREATE INDEX idx_review_worker_created ON reviews(worker_id, created_at);
