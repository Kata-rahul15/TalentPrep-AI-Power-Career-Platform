-- Authentication-Service Quota Projection Columns Migration

ALTER TABLE tbl_users ADD COLUMN IF NOT EXISTS resume_uploads_used INT DEFAULT 0;
ALTER TABLE tbl_users ADD COLUMN IF NOT EXISTS interview_sessions_used INT DEFAULT 0;
ALTER TABLE tbl_users ADD COLUMN IF NOT EXISTS resume_quota_limit INT DEFAULT 3;
ALTER TABLE tbl_users ADD COLUMN IF NOT EXISTS interview_quota_limit INT DEFAULT 3;
