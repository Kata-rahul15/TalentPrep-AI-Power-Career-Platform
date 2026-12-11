-- Resume-RAG-Service Durable AI Usage Outbox & Cost Calculation Migration

CREATE TABLE IF NOT EXISTS resume_ai_usage_outbox (
    id UUID PRIMARY KEY,
    usage_id VARCHAR(150) NOT NULL UNIQUE,
    source_service VARCHAR(60) NOT NULL DEFAULT 'RESUME_RAG_SERVICE',
    user_id UUID NOT NULL,
    feature_name VARCHAR(80) NOT NULL,
    operation_name VARCHAR(80) NOT NULL,
    request_id VARCHAR(150),
    resume_id VARCHAR(150),
    provider VARCHAR(50) NOT NULL,
    model VARCHAR(120) NOT NULL,
    input_tokens BIGINT NOT NULL DEFAULT 0 CHECK (input_tokens >= 0),
    output_tokens BIGINT NOT NULL DEFAULT 0 CHECK (output_tokens >= 0),
    cached_input_tokens BIGINT NOT NULL DEFAULT 0 CHECK (cached_input_tokens >= 0),
    other_tokens BIGINT NOT NULL DEFAULT 0 CHECK (other_tokens >= 0),
    total_tokens BIGINT NOT NULL DEFAULT 0 CHECK (total_tokens >= 0),
    token_breakdown TEXT,
    input_cost NUMERIC(18, 8),
    output_cost NUMERIC(18, 8),
    cached_input_cost NUMERIC(18, 8),
    other_cost NUMERIC(18, 8),
    total_cost NUMERIC(18, 8),
    currency VARCHAR(10),
    pricing_version VARCHAR(50),
    calculation_status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    calculation_timestamp TIMESTAMP WITH TIME ZONE,
    request_duration_ms BIGINT,
    metadata_source VARCHAR(40),
    call_succeeded BOOLEAN NOT NULL DEFAULT TRUE,
    usage_timestamp TIMESTAMP WITH TIME ZONE NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    attempts INT NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    delivered_at TIMESTAMP WITH TIME ZONE,
    last_error TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

ALTER TABLE resume_ai_usage_outbox ADD COLUMN IF NOT EXISTS source_service VARCHAR(60) NOT NULL DEFAULT 'RESUME_RAG_SERVICE';
ALTER TABLE resume_ai_usage_outbox ADD COLUMN IF NOT EXISTS other_tokens BIGINT NOT NULL DEFAULT 0;
ALTER TABLE resume_ai_usage_outbox ADD COLUMN IF NOT EXISTS total_tokens BIGINT NOT NULL DEFAULT 0;
ALTER TABLE resume_ai_usage_outbox ADD COLUMN IF NOT EXISTS token_breakdown TEXT;
ALTER TABLE resume_ai_usage_outbox ADD COLUMN IF NOT EXISTS input_cost NUMERIC(18, 8);
ALTER TABLE resume_ai_usage_outbox ADD COLUMN IF NOT EXISTS output_cost NUMERIC(18, 8);
ALTER TABLE resume_ai_usage_outbox ADD COLUMN IF NOT EXISTS cached_input_cost NUMERIC(18, 8);
ALTER TABLE resume_ai_usage_outbox ADD COLUMN IF NOT EXISTS other_cost NUMERIC(18, 8);
ALTER TABLE resume_ai_usage_outbox ADD COLUMN IF NOT EXISTS total_cost NUMERIC(18, 8);
ALTER TABLE resume_ai_usage_outbox ADD COLUMN IF NOT EXISTS currency VARCHAR(10);
ALTER TABLE resume_ai_usage_outbox ADD COLUMN IF NOT EXISTS pricing_version VARCHAR(50);
ALTER TABLE resume_ai_usage_outbox ADD COLUMN IF NOT EXISTS calculation_status VARCHAR(30) NOT NULL DEFAULT 'PENDING';
ALTER TABLE resume_ai_usage_outbox ADD COLUMN IF NOT EXISTS calculation_timestamp TIMESTAMP WITH TIME ZONE;
ALTER TABLE resume_ai_usage_outbox ADD COLUMN IF NOT EXISTS request_duration_ms BIGINT;
ALTER TABLE resume_ai_usage_outbox ADD COLUMN IF NOT EXISTS metadata_source VARCHAR(40);
ALTER TABLE resume_ai_usage_outbox ADD COLUMN IF NOT EXISTS delivered_at TIMESTAMP WITH TIME ZONE;

CREATE INDEX IF NOT EXISTS idx_resume_outbox_status_next ON resume_ai_usage_outbox (status, next_attempt_at);
CREATE INDEX IF NOT EXISTS idx_resume_outbox_calc_status ON resume_ai_usage_outbox (calculation_status, created_at);
CREATE INDEX IF NOT EXISTS idx_resume_outbox_user_ts ON resume_ai_usage_outbox (user_id, usage_timestamp DESC);
