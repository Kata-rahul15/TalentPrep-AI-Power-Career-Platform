-- Payment-Service V6 (PostgreSQL-specific): Idempotently restore V1 foreign keys if missing on baselined databases.
-- Checks pg_constraint in the active schema so fresh PostgreSQL DBs (where V1 already created FKs) do not get duplicates.

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint c
        JOIN pg_class t ON t.oid = c.conrelid
        JOIN pg_namespace n ON n.oid = t.relnamespace
        JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum = ANY (c.conkey)
        WHERE n.nspname = current_schema()
          AND t.relname = 'payment_orders'
          AND c.contype = 'f'
          AND a.attname = 'plan_id'
    ) THEN
        ALTER TABLE payment_orders
            ADD CONSTRAINT fk_payment_orders_plan_id FOREIGN KEY (plan_id) REFERENCES plans (id);
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint c
        JOIN pg_class t ON t.oid = c.conrelid
        JOIN pg_namespace n ON n.oid = t.relnamespace
        JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum = ANY (c.conkey)
        WHERE n.nspname = current_schema()
          AND t.relname = 'payment_transactions'
          AND c.contype = 'f'
          AND a.attname = 'payment_order_id'
    ) THEN
        ALTER TABLE payment_transactions
            ADD CONSTRAINT fk_payment_transactions_order_id FOREIGN KEY (payment_order_id) REFERENCES payment_orders (id);
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint c
        JOIN pg_class t ON t.oid = c.conrelid
        JOIN pg_namespace n ON n.oid = t.relnamespace
        JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum = ANY (c.conkey)
        WHERE n.nspname = current_schema()
          AND t.relname = 'subscriptions'
          AND c.contype = 'f'
          AND a.attname = 'plan_id'
    ) THEN
        ALTER TABLE subscriptions
            ADD CONSTRAINT fk_subscriptions_plan_id FOREIGN KEY (plan_id) REFERENCES plans (id);
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint c
        JOIN pg_class t ON t.oid = c.conrelid
        JOIN pg_namespace n ON n.oid = t.relnamespace
        JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum = ANY (c.conkey)
        WHERE n.nspname = current_schema()
          AND t.relname = 'subscriptions'
          AND c.contype = 'f'
          AND a.attname = 'payment_order_id'
    ) THEN
        ALTER TABLE subscriptions
            ADD CONSTRAINT fk_subscriptions_payment_order_id FOREIGN KEY (payment_order_id) REFERENCES payment_orders (id);
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint c
        JOIN pg_class t ON t.oid = c.conrelid
        JOIN pg_namespace n ON n.oid = t.relnamespace
        JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum = ANY (c.conkey)
        WHERE n.nspname = current_schema()
          AND t.relname = 'subscription_entitlements'
          AND c.contype = 'f'
          AND a.attname = 'subscription_id'
    ) THEN
        ALTER TABLE subscription_entitlements
            ADD CONSTRAINT fk_subscription_entitlements_sub_id FOREIGN KEY (subscription_id) REFERENCES subscriptions (id);
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint c
        JOIN pg_class t ON t.oid = c.conrelid
        JOIN pg_namespace n ON n.oid = t.relnamespace
        JOIN pg_attribute a ON a.attrelid = t.oid AND a.attnum = ANY (c.conkey)
        WHERE n.nspname = current_schema()
          AND t.relname = 'quota_reservations'
          AND c.contype = 'f'
          AND a.attname = 'quota_usage_id'
    ) THEN
        ALTER TABLE quota_reservations
            ADD CONSTRAINT fk_quota_reservations_usage_id FOREIGN KEY (quota_usage_id) REFERENCES quota_usage (id);
    END IF;
END
$$;
