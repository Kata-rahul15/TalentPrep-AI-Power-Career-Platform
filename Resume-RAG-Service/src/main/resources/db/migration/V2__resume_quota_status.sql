-- Resume quota finalization & upload idempotency columns

ALTER TABLE resumes ADD COLUMN IF NOT EXISTS quota_reservation_id UUID;
ALTER TABLE resumes ADD COLUMN IF NOT EXISTS quota_status VARCHAR(30);
ALTER TABLE resumes ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(150);

CREATE INDEX IF NOT EXISTS idx_resumes_user_idemp ON resumes (user_id, idempotency_key);
CREATE INDEX IF NOT EXISTS idx_resumes_quota_status ON resumes (quota_status);
