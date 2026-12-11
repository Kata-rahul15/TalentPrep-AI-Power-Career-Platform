-- Ensure interview_sessions quota reservation & status columns exist

ALTER TABLE interview_sessions ADD COLUMN IF NOT EXISTS quota_reservation_id UUID;
ALTER TABLE interview_sessions ADD COLUMN IF NOT EXISTS quota_status VARCHAR(30);

CREATE INDEX IF NOT EXISTS idx_interview_sessions_quota_status ON interview_sessions (quota_status);
CREATE INDEX IF NOT EXISTS idx_interview_sessions_status_expires ON interview_sessions (status, expires_at);
