-- TalentPrep Payment Service V1 Schema
-- All timestamps stored in UTC (TIMESTAMP WITH TIME ZONE); payment amounts in minor units (BIGINT); AI costs in NUMERIC(18,8).

CREATE TABLE plans (
    id UUID PRIMARY KEY,
    plan_code VARCHAR(50) NOT NULL UNIQUE,
    name VARCHAR(120) NOT NULL,
    description TEXT,
    amount_minor BIGINT NOT NULL CHECK (amount_minor >= 0),
    currency VARCHAR(10) NOT NULL DEFAULT 'INR',
    billing_interval VARCHAR(30) NOT NULL DEFAULT 'MONTHLY',
    duration_days INT NOT NULL DEFAULT 30 CHECK (duration_days > 0),
    feature_limits TEXT NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE billing_profiles (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL UNIQUE,
    email VARCHAR(255),
    default_provider VARCHAR(30) NOT NULL DEFAULT 'RAZORPAY',
    billing_country VARCHAR(10) NOT NULL DEFAULT 'IN',
    currency VARCHAR(10) NOT NULL DEFAULT 'INR',
    is_demo_account BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE payment_orders (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    plan_id UUID NOT NULL REFERENCES plans(id),
    plan_code VARCHAR(50) NOT NULL,
    provider VARCHAR(30) NOT NULL,
    provider_order_id VARCHAR(150),
    idempotency_key VARCHAR(150) NOT NULL,
    amount_minor BIGINT NOT NULL CHECK (amount_minor >= 0),
    currency VARCHAR(10) NOT NULL,
    payment_mode VARCHAR(20) NOT NULL,
    status VARCHAR(30) NOT NULL,
    request_hash VARCHAR(128) NOT NULL,
    checkout_payload TEXT,
    failure_code VARCHAR(100),
    failure_message TEXT,
    expires_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_payment_orders_user_idemp UNIQUE (user_id, idempotency_key),
    CONSTRAINT uq_payment_orders_provider_order UNIQUE (provider, provider_order_id)
);

CREATE INDEX idx_payment_orders_user_created ON payment_orders (user_id, created_at DESC);
CREATE INDEX idx_payment_orders_status_updated ON payment_orders (status, updated_at);

CREATE TABLE payment_transactions (
    id UUID PRIMARY KEY,
    payment_order_id UUID NOT NULL REFERENCES payment_orders(id),
    user_id UUID NOT NULL,
    provider VARCHAR(30) NOT NULL,
    provider_payment_id VARCHAR(150),
    provider_signature VARCHAR(255),
    status VARCHAR(30) NOT NULL,
    refund_status VARCHAR(30) NOT NULL DEFAULT 'NONE',
    amount_minor BIGINT NOT NULL CHECK (amount_minor >= 0),
    refunded_amount_minor BIGINT NOT NULL DEFAULT 0 CHECK (refunded_amount_minor >= 0),
    currency VARCHAR(10) NOT NULL,
    payment_mode VARCHAR(20) NOT NULL,
    provider_refund_id VARCHAR(150),
    failure_code VARCHAR(100),
    failure_message TEXT,
    paid_at TIMESTAMP WITH TIME ZONE,
    refunded_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_payment_tx_provider_payment UNIQUE (provider, provider_payment_id)
);

CREATE INDEX idx_payment_tx_order ON payment_transactions (payment_order_id);
CREATE INDEX idx_payment_tx_user_created ON payment_transactions (user_id, created_at DESC);

CREATE TABLE subscriptions (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    plan_id UUID NOT NULL REFERENCES plans(id),
    plan_code VARCHAR(50) NOT NULL,
    source VARCHAR(30) NOT NULL,
    status VARCHAR(30) NOT NULL,
    payment_order_id UUID UNIQUE REFERENCES payment_orders(id),
    entitlement_version BIGINT NOT NULL DEFAULT 1,
    granted_by_admin_id UUID,
    grant_reason TEXT,
    current_period_start TIMESTAMP WITH TIME ZONE NOT NULL,
    current_period_end TIMESTAMP WITH TIME ZONE NOT NULL,
    cancelled_at TIMESTAMP WITH TIME ZONE,
    revoked_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_subscriptions_user_status ON subscriptions (user_id, status, current_period_end DESC);

CREATE TABLE subscription_entitlements (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL UNIQUE,
    subscription_id UUID REFERENCES subscriptions(id),
    plan_code VARCHAR(50) NOT NULL,
    source VARCHAR(30) NOT NULL,
    status VARCHAR(30) NOT NULL,
    entitlement_version BIGINT NOT NULL DEFAULT 1,
    feature_limits TEXT NOT NULL,
    effective_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE quota_usage (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    feature_key VARCHAR(60) NOT NULL,
    plan_code VARCHAR(50) NOT NULL,
    period_start TIMESTAMP WITH TIME ZONE NOT NULL,
    period_end TIMESTAMP WITH TIME ZONE NOT NULL,
    limit_count INT NOT NULL CHECK (limit_count >= 0),
    reserved_count INT NOT NULL DEFAULT 0 CHECK (reserved_count >= 0),
    consumed_count INT NOT NULL DEFAULT 0 CHECK (consumed_count >= 0),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_quota_usage_user_feature_period UNIQUE (user_id, feature_key, period_start)
);

CREATE INDEX idx_quota_usage_user_period ON quota_usage (user_id, period_end DESC);

CREATE TABLE quota_reservations (
    id UUID PRIMARY KEY,
    quota_usage_id UUID NOT NULL REFERENCES quota_usage(id),
    user_id UUID NOT NULL,
    feature_key VARCHAR(60) NOT NULL,
    idempotency_key VARCHAR(150) NOT NULL,
    resource_reference_id VARCHAR(150),
    status VARCHAR(30) NOT NULL,
    failure_reason TEXT,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_quota_res_user_feature_idemp UNIQUE (user_id, feature_key, idempotency_key)
);

CREATE TABLE credit_ledger (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    entry_type VARCHAR(40) NOT NULL,
    amount BIGINT NOT NULL,
    reference_type VARCHAR(50) NOT NULL,
    reference_id VARCHAR(150) NOT NULL,
    idempotency_key VARCHAR(150) NOT NULL UNIQUE,
    description TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_credit_ledger_user_created ON credit_ledger (user_id, created_at DESC);

CREATE TABLE model_pricing (
    id UUID PRIMARY KEY,
    provider VARCHAR(50) NOT NULL,
    model VARCHAR(120) NOT NULL,
    pricing_version VARCHAR(50) NOT NULL,
    input_rate_per_million NUMERIC(18, 8) NOT NULL CHECK (input_rate_per_million >= 0),
    output_rate_per_million NUMERIC(18, 8) NOT NULL CHECK (output_rate_per_million >= 0),
    cached_input_rate_per_million NUMERIC(18, 8) NOT NULL DEFAULT 0 CHECK (cached_input_rate_per_million >= 0),
    currency VARCHAR(10) NOT NULL DEFAULT 'USD',
    effective_from TIMESTAMP WITH TIME ZONE NOT NULL,
    effective_to TIMESTAMP WITH TIME ZONE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_model_pricing_provider_model_ver UNIQUE (provider, model, pricing_version)
);

CREATE TABLE ai_usage_records (
    id UUID PRIMARY KEY,
    usage_id VARCHAR(150) NOT NULL UNIQUE,
    user_id UUID NOT NULL,
    source_service VARCHAR(60) NOT NULL,
    feature_name VARCHAR(80) NOT NULL,
    operation_name VARCHAR(80) NOT NULL,
    request_id VARCHAR(150),
    session_id VARCHAR(150),
    resume_id VARCHAR(150),
    provider VARCHAR(50) NOT NULL,
    model VARCHAR(120) NOT NULL,
    input_tokens BIGINT NOT NULL DEFAULT 0 CHECK (input_tokens >= 0),
    output_tokens BIGINT NOT NULL DEFAULT 0 CHECK (output_tokens >= 0),
    cached_input_tokens BIGINT NOT NULL DEFAULT 0 CHECK (cached_input_tokens >= 0),
    call_succeeded BOOLEAN NOT NULL DEFAULT TRUE,
    cost_amount NUMERIC(18, 8),
    cost_currency VARCHAR(10) DEFAULT 'USD',
    pricing_version VARCHAR(50),
    cost_status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    usage_timestamp TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_ai_usage_user_ts ON ai_usage_records (user_id, usage_timestamp DESC);
CREATE INDEX idx_ai_usage_cost_status ON ai_usage_records (cost_status, created_at);
CREATE INDEX idx_ai_usage_service_model ON ai_usage_records (source_service, model, usage_timestamp);

CREATE TABLE ai_usage_daily_aggregates (
    id UUID PRIMARY KEY,
    usage_date DATE NOT NULL,
    user_id UUID,
    source_service VARCHAR(60) NOT NULL,
    provider VARCHAR(50) NOT NULL,
    model VARCHAR(120) NOT NULL,
    total_requests BIGINT NOT NULL DEFAULT 0,
    total_input_tokens BIGINT NOT NULL DEFAULT 0,
    total_output_tokens BIGINT NOT NULL DEFAULT 0,
    total_cached_input_tokens BIGINT NOT NULL DEFAULT 0,
    total_cost_amount NUMERIC(18, 8) NOT NULL DEFAULT 0,
    cost_currency VARCHAR(10) NOT NULL DEFAULT 'USD',
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_ai_daily_agg UNIQUE (usage_date, user_id, source_service, provider, model)
);

CREATE TABLE webhook_events (
    id UUID PRIMARY KEY,
    provider VARCHAR(30) NOT NULL,
    provider_event_id VARCHAR(150) NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    payload_hash VARCHAR(128) NOT NULL,
    raw_payload TEXT NOT NULL,
    processing_status VARCHAR(30) NOT NULL,
    attempts INT NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP WITH TIME ZONE,
    received_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    processed_at TIMESTAMP WITH TIME ZONE,
    last_error TEXT,
    CONSTRAINT uq_webhook_provider_event UNIQUE (provider, provider_event_id)
);

CREATE INDEX idx_webhook_status_next ON webhook_events (processing_status, next_attempt_at);

CREATE TABLE outbox_events (
    id UUID PRIMARY KEY,
    event_id VARCHAR(150) NOT NULL UNIQUE,
    aggregate_type VARCHAR(60) NOT NULL,
    aggregate_id VARCHAR(150) NOT NULL,
    event_type VARCHAR(80) NOT NULL,
    target_service VARCHAR(60) NOT NULL,
    payload TEXT NOT NULL,
    status VARCHAR(30) NOT NULL,
    attempts INT NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_error TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    processed_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX idx_outbox_status_next ON outbox_events (status, next_attempt_at);

CREATE TABLE scheduled_job_executions (
    id UUID PRIMARY KEY,
    job_name VARCHAR(80) NOT NULL,
    execution_key VARCHAR(150) NOT NULL,
    status VARCHAR(30) NOT NULL,
    locked_by VARCHAR(120),
    lease_until TIMESTAMP WITH TIME ZONE,
    started_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at TIMESTAMP WITH TIME ZONE,
    attempts INT NOT NULL DEFAULT 1,
    processed_count INT NOT NULL DEFAULT 0,
    error_message TEXT,
    CONSTRAINT uq_job_name_execution_key UNIQUE (job_name, execution_key)
);

CREATE INDEX idx_scheduled_jobs_name_started ON scheduled_job_executions (job_name, started_at DESC);

CREATE TABLE admin_audit_logs (
    id UUID PRIMARY KEY,
    admin_user_id UUID NOT NULL,
    admin_email VARCHAR(255),
    target_user_id UUID,
    action VARCHAR(80) NOT NULL,
    reason TEXT NOT NULL,
    metadata TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_admin_audit_target_created ON admin_audit_logs (target_user_id, created_at DESC);
