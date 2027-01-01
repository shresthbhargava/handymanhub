-- Re-consent: a worker moving to a newer consent version. The old row is kept as
-- history and marked superseded, which is not a withdrawal. A consent is active
-- when both withdrawn_at and superseded_at are NULL.
ALTER TABLE consents ADD COLUMN superseded_at DATETIME(6) NULL;
