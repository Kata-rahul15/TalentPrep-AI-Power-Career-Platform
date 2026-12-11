-- Payment-Service V3 Schema: Durable Usage Batches, Batch Items, Cost Ledger, and Enriched Usage Records

ALTER TABLE ai_usage_records ADD COLUMN IF NOT EXISTS interview_id VARCHAR(150);
ALTER TABLE ai_usage_records ADD COLUMN IF NOT EXISTS answer_id VARCHAR(150);
ALTER TABLE ai_usage_records ADD COLUMN IF NOT EXISTS question_id VARCHAR(150);
ALTER TABLE ai_usage_records ADD COLUMN IF NOT EXISTS evaluation_task_id VARCHAR(150);
ALTER TABLE ai_usage_records ADD COLUMN IF NOT EXISTS other_tokens BIGINT NOT NULL DEFAULT 0;
ALTER TABLE ai_usage_records ADD COLUMN IF NOT EXISTS total_tokens BIGINT NOT NULL DEFAULT 0;
ALTER TABLE ai_usage_records ADD COLUMN IF NOT EXISTS token_breakdown TEXT;
ALTER TABLE ai_usage_records ADD COLUMN IF NOT EXISTS input_cost NUMERIC(18, 8);
ALTER TABLE ai_usage_records ADD COLUMN IF NOT EXISTS output_cost NUMERIC(18, 8);
ALTER TABLE ai_usage_records ADD COLUMN IF NOT EXISTS cached_input_cost NUMERIC(18, 8);
ALTER TABLE ai_usage_records ADD COLUMN IF NOT EXISTS other_cost NUMERIC(18, 8);
ALTER TABLE ai_usage_records ADD COLUMN IF NOT EXISTS calculation_status VARCHAR(30) NOT NULL DEFAULT 'PENDING';
ALTER TABLE ai_usage_records ADD COLUMN IF NOT EXISTS calculation_timestamp TIMESTAMP WITH TIME ZONE;
ALTER TABLE ai_usage_records ADD COLUMN IF NOT EXISTS request_duration_ms BIGINT;
ALTER TABLE ai_usage_records ADD COLUMN IF NOT EXISTS metadata_source VARCHAR(40);
ALTER TABLE ai_usage_records ADD COLUMN IF NOT EXISTS batch_id VARCHAR(100);
ALTER TABLE ai_usage_records ADD COLUMN IF NOT EXISTS batch_status VARCHAR(30) NOT NULL DEFAULT 'RECEIVED';
ALTER TABLE ai_usage_records ADD COLUMN IF NOT EXISTS ledger_posted BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS idx_ai_usage_batch_status ON ai_usage_records (batch_status, created_at);
CREATE INDEX IF NOT EXISTS idx_ai_usage_batch_id ON ai_usage_records (batch_id);
CREATE INDEX IF NOT EXISTS idx_ai_usage_calc_status ON ai_usage_records (calculation_status, created_at);

CREATE TABLE IF NOT EXISTS usage_batches (
    id UUID PRIMARY KEY,
    batch_id VARCHAR(100) NOT NULL UNIQUE,
    source_service VARCHAR(60) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'SCHEDULED',
    record_count INT NOT NULL DEFAULT 0,
    successful_records INT NOT NULL DEFAULT 0,
    failed_records INT NOT NULL DEFAULT 0,
    attempts INT NOT NULL DEFAULT 0,
    max_attempts INT NOT NULL DEFAULT 5,
    scheduled_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    started_at TIMESTAMP WITH TIME ZONE,
    completed_at TIMESTAMP WITH TIME ZONE,
    duration_ms BIGINT,
    locked_by VARCHAR(120),
    lease_until TIMESTAMP WITH TIME ZONE,
    last_error TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_usage_batches_batch_id UNIQUE (batch_id)
);

CREATE INDEX IF NOT EXISTS idx_usage_batches_status_next ON usage_batches (status, next_attempt_at);
CREATE INDEX IF NOT EXISTS idx_usage_batches_source_sched ON usage_batches (source_service, scheduled_at);

CREATE TABLE IF NOT EXISTS usage_batch_items (
    id UUID PRIMARY KEY,
    batch_id VARCHAR(100) NOT NULL,
    usage_id VARCHAR(150) NOT NULL UNIQUE,
    processing_status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    error_message TEXT,
    processed_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_usage_batch_items_usage_id UNIQUE (usage_id)
);

CREATE INDEX IF NOT EXISTS idx_usage_batch_items_batch_status ON usage_batch_items (batch_id, processing_status);

CREATE TABLE IF NOT EXISTS ai_cost_ledger (
    id UUID PRIMARY KEY,
    usage_id VARCHAR(150) NOT NULL UNIQUE,
    batch_id VARCHAR(100) NOT NULL,
    user_id UUID NOT NULL,
    source_service VARCHAR(60) NOT NULL,
    feature_name VARCHAR(80) NOT NULL,
    operation_name VARCHAR(80) NOT NULL,
    provider VARCHAR(50) NOT NULL,
    model VARCHAR(120) NOT NULL,
    input_tokens BIGINT NOT NULL DEFAULT 0,
    output_tokens BIGINT NOT NULL DEFAULT 0,
    cached_input_tokens BIGINT NOT NULL DEFAULT 0,
    other_tokens BIGINT NOT NULL DEFAULT 0,
    total_tokens BIGINT NOT NULL DEFAULT 0,
    input_cost NUMERIC(18, 8),
    output_cost NUMERIC(18, 8),
    cached_input_cost NUMERIC(18, 8),
    other_cost NUMERIC(18, 8),
    total_cost NUMERIC(18, 8),
    currency VARCHAR(10),
    pricing_version VARCHAR(50),
    ledger_status VARCHAR(30) NOT NULL,
    usage_timestamp TIMESTAMP WITH TIME ZONE NOT NULL,
    posted_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_ai_cost_ledger_usage_id UNIQUE (usage_id)
);

CREATE INDEX IF NOT EXISTS idx_ai_cost_ledger_batch ON ai_cost_ledger (batch_id);
CREATE INDEX IF NOT EXISTS idx_ai_cost_ledger_user_ts ON ai_cost_ledger (user_id, usage_timestamp DESC);
