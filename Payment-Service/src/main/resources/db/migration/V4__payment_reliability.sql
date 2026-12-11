-- Payment-Service V4 Schema: Checkout cancellation, receipt reconciliation, and durable webhook processing leases

ALTER TABLE payment_orders ADD COLUMN IF NOT EXISTS receipt VARCHAR(80);
ALTER TABLE payment_orders ADD COLUMN IF NOT EXISTS provider_call_attempted BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS idx_payment_orders_provider_receipt ON payment_orders (provider, receipt);

ALTER TABLE webhook_events ADD COLUMN IF NOT EXISTS processing_started_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE webhook_events ADD COLUMN IF NOT EXISTS processing_lease_until TIMESTAMP WITH TIME ZONE;
ALTER TABLE webhook_events ADD COLUMN IF NOT EXISTS locked_by VARCHAR(120);

CREATE INDEX IF NOT EXISTS idx_webhook_status_lease ON webhook_events (processing_status, processing_lease_until);
