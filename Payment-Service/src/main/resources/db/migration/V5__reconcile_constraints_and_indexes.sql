-- Payment-Service V5 Schema: Reconcile live Hibernate-created constraints and indexes with V1-V4.
-- Safe and idempotent on both fresh databases (V1->V5) and baselined Supabase databases (baseline V4->V5).

-- 1. Fix stale Hibernate check constraint on webhook_events.processing_status that omitted 'PROCESSING'
ALTER TABLE webhook_events DROP CONSTRAINT IF EXISTS webhook_events_processing_status_check;
ALTER TABLE webhook_events ADD CONSTRAINT webhook_events_processing_status_check
    CHECK (processing_status IN ('RECEIVED', 'PROCESSING', 'PROCESSED', 'DUPLICATE', 'RETRY_SCHEDULED', 'FAILED', 'IGNORED'));

-- 2. Reconcile all V1, V3, and V4 non-unique performance indexes idempotently
CREATE INDEX IF NOT EXISTS idx_payment_orders_user_created ON payment_orders (user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_payment_orders_status_updated ON payment_orders (status, updated_at);
CREATE INDEX IF NOT EXISTS idx_payment_tx_order ON payment_transactions (payment_order_id);
CREATE INDEX IF NOT EXISTS idx_payment_tx_user_created ON payment_transactions (user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_subscriptions_user_status ON subscriptions (user_id, status, current_period_end DESC);
CREATE INDEX IF NOT EXISTS idx_quota_usage_user_period ON quota_usage (user_id, period_end DESC);
CREATE INDEX IF NOT EXISTS idx_credit_ledger_user_created ON credit_ledger (user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_ai_usage_user_ts ON ai_usage_records (user_id, usage_timestamp DESC);
CREATE INDEX IF NOT EXISTS idx_ai_usage_cost_status ON ai_usage_records (cost_status, created_at);
CREATE INDEX IF NOT EXISTS idx_ai_usage_service_model ON ai_usage_records (source_service, model, usage_timestamp);
CREATE INDEX IF NOT EXISTS idx_webhook_status_next ON webhook_events (processing_status, next_attempt_at);
CREATE INDEX IF NOT EXISTS idx_outbox_status_next ON outbox_events (status, next_attempt_at);
CREATE INDEX IF NOT EXISTS idx_scheduled_jobs_name_started ON scheduled_job_executions (job_name, started_at DESC);
CREATE INDEX IF NOT EXISTS idx_admin_audit_target_created ON admin_audit_logs (target_user_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_ai_usage_batch_status ON ai_usage_records (batch_status, created_at);
CREATE INDEX IF NOT EXISTS idx_ai_usage_batch_id ON ai_usage_records (batch_id);
CREATE INDEX IF NOT EXISTS idx_ai_usage_calc_status ON ai_usage_records (calculation_status, created_at);
CREATE INDEX IF NOT EXISTS idx_usage_batches_status_next ON usage_batches (status, next_attempt_at);
CREATE INDEX IF NOT EXISTS idx_usage_batches_source_sched ON usage_batches (source_service, scheduled_at);
CREATE INDEX IF NOT EXISTS idx_usage_batch_items_batch_status ON usage_batch_items (batch_id, processing_status);
CREATE INDEX IF NOT EXISTS idx_ai_cost_ledger_batch ON ai_cost_ledger (batch_id);
CREATE INDEX IF NOT EXISTS idx_ai_cost_ledger_user_ts ON ai_cost_ledger (user_id, usage_timestamp DESC);

CREATE INDEX IF NOT EXISTS idx_payment_orders_provider_receipt ON payment_orders (provider, receipt);
CREATE INDEX IF NOT EXISTS idx_webhook_status_lease ON webhook_events (processing_status, processing_lease_until);
