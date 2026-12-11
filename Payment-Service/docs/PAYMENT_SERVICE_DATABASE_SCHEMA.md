# TalentPrep Payment Service — Database Schema & Migrations

> **Database:** PostgreSQL (`talentprep_payments`)  
> **Migration Tool:** Flyway (`src/main/resources/db/migration`)  
> **Precision Rules:** Integer minor units (`BIGINT`) for currency amounts; `NUMERIC(18, 8)` for AI provider token costs; UTC `TIMESTAMPTZ` for all timestamps.

---

## Entity Relationship Diagram

```mermaid
erDiagram
    PLANS ||--o{ PAYMENT_ORDERS : "referenced by"
    PLANS ||--o{ SUBSCRIPTIONS : "governs"
    PAYMENT_ORDERS ||--o{ PAYMENT_TRANSACTIONS : "records"
    PAYMENT_ORDERS ||--o| SUBSCRIPTIONS : "grants"
    SUBSCRIPTIONS ||--o{ SUBSCRIPTION_ENTITLEMENTS : "materializes"
    QUOTA_USAGE ||--o{ QUOTA_RESERVATIONS : "tracks"
    MODEL_PRICING ||--o{ AI_USAGE_RECORDS : "prices"

    PLANS {
        uuid id PK
        varchar plan_code UK "FREE, PRO, PRO_PLUS"
        varchar name
        bigint amount_minor "INR paise"
        varchar currency "INR"
        int duration_days "30"
        jsonb feature_limits
        boolean active
    }

    BILLING_PROFILES {
        uuid id PK
        uuid user_id UK
        varchar default_provider "RAZORPAY"
        varchar billing_country "IN"
        varchar currency "INR"
    }

    PAYMENT_ORDERS {
        uuid id PK
        uuid user_id
        uuid plan_id FK
        varchar plan_code
        varchar provider "RAZORPAY, DUMMY"
        varchar provider_order_id
        varchar receipt "tp_... (V4)"
        boolean provider_call_attempted "V4 timeout recovery"
        varchar idempotency_key
        bigint amount_minor
        varchar currency
        varchar payment_mode "LIVE, TEST, DUMMY"
        varchar status "CREATED, PENDING, PROCESSING, SUCCEEDED, FAILED, CANCELLED"
    }

    PAYMENT_TRANSACTIONS {
        uuid id PK
        uuid payment_order_id FK
        uuid user_id
        varchar provider
        varchar provider_payment_id
        varchar status
        varchar refund_status "NONE, REFUND_PENDING, REFUNDED, REFUND_FAILED"
        bigint amount_minor
        bigint refunded_amount_minor
        varchar payment_mode
        timestamptz paid_at
    }

    SUBSCRIPTIONS {
        uuid id PK
        uuid user_id
        uuid plan_id FK
        varchar plan_code
        varchar source "FREE_DEFAULT, PAID, ADMIN_GRANTED, PROMOTIONAL"
        varchar status "ACTIVE, EXPIRED, REVOKED, CANCELLED"
        uuid payment_order_id FK "Nullable, UK when set"
        bigint entitlement_version
        timestamptz current_period_start
        timestamptz current_period_end
    }

    SUBSCRIPTION_ENTITLEMENTS {
        uuid id PK
        uuid user_id UK
        uuid subscription_id FK
        varchar plan_code
        varchar source
        varchar status
        bigint entitlement_version
        jsonb feature_limits
        timestamptz effective_at
        timestamptz expires_at
    }

    QUOTA_USAGE {
        uuid id PK
        uuid user_id
        varchar feature_key "RESUME_UPLOAD, INTERVIEW_SESSION"
        timestamptz period_start
        timestamptz period_end
        int limit_count
        int reserved_count
        int consumed_count
    }

    QUOTA_RESERVATIONS {
        uuid id PK
        uuid quota_usage_id FK
        uuid user_id
        varchar feature_key
        varchar idempotency_key
        varchar resource_reference_id
        varchar status "RESERVED, CONSUMED, RELEASED, EXPIRED"
    }

    CREDIT_LEDGER {
        uuid id PK
        uuid user_id
        varchar entry_type
        bigint amount
        varchar reference_type
        varchar reference_id
        varchar idempotency_key
    }

    MODEL_PRICING {
        uuid id PK
        varchar provider
        varchar model
        varchar pricing_version
        numeric input_rate_per_million
        numeric output_rate_per_million
        numeric cached_input_rate_per_million
        varchar currency
        timestamptz effective_from
        timestamptz effective_to
        boolean active
    }

    AI_USAGE_RECORDS {
        uuid id PK
        varchar usage_id UK
        uuid user_id
        varchar source_service
        varchar feature_name
        varchar operation_name
        varchar provider
        varchar model
        bigint input_tokens
        bigint output_tokens
        bigint cached_input_tokens
        bigint other_tokens
        bigint total_tokens
        numeric input_cost
        numeric output_cost
        numeric cached_input_cost
        numeric cost_amount
        varchar cost_currency
        varchar pricing_version
        varchar cost_status "CALCULATED, UNPRICED, METADATA_UNAVAILABLE"
        varchar batch_id
        varchar batch_status "RECEIVED, SCHEDULED, PROCESSING, COMPLETED, RETRY_PENDING, FAILED"
        boolean ledger_posted
        timestamptz usage_timestamp
    }

    USAGE_BATCHES {
        uuid id PK
        varchar batch_id UK
        varchar source_service
        varchar status "SCHEDULED, PROCESSING, COMPLETED, RETRY_PENDING, FAILED"
        int record_count
        int successful_records
        int failed_records
        int attempts
        timestamptz scheduled_at
        timestamptz next_attempt_at
        varchar locked_by
        timestamptz lease_until
    }

    USAGE_BATCH_ITEMS {
        uuid id PK
        varchar batch_id
        varchar usage_id UK
        varchar processing_status "PENDING, PROCESSED, FAILED"
    }

    AI_COST_LEDGER {
        uuid id PK
        varchar usage_id UK
        varchar batch_id
        uuid user_id
        varchar source_service
        varchar provider
        varchar model
        numeric total_cost
        varchar currency
        varchar pricing_version
        varchar ledger_status "POSTED, UNPRICED"
    }

    WEBHOOK_EVENTS {
        uuid id PK
        varchar provider
        varchar provider_event_id
        varchar event_type
        varchar payload_hash
        varchar processing_status "RECEIVED, PROCESSING, PROCESSED, RETRY_SCHEDULED, FAILED, DUPLICATE, IGNORED"
        int attempts
        timestamptz processing_started_at "V4"
        timestamptz processing_lease_until "V4"
        varchar locked_by "V4"
        text last_error
    }

    OUTBOX_EVENTS {
        uuid id PK
        varchar aggregate_type
        varchar aggregate_id
        varchar event_type
        jsonb payload
        varchar status "PENDING, PROCESSING, DELIVERED, DEAD_LETTER"
        int attempts
        timestamptz next_attempt_at
    }

    SCHEDULED_JOB_EXECUTIONS {
        uuid id PK
        varchar job_name
        varchar execution_key
        varchar status "RUNNING, SUCCEEDED, FAILED"
        varchar locked_by
        int attempts
        text error_message
    }

    ADMIN_AUDIT_LOGS {
        uuid id PK
        uuid admin_user_id
        varchar admin_email
        uuid target_user_id
        varchar action
        text reason
        jsonb metadata
        timestamptz created_at
    }
```

---

## Key Unique Constraints & Locking Invariants

1. `payment_orders`: `UNIQUE (user_id, idempotency_key)` and `UNIQUE (provider, provider_order_id)`.
2. `payment_transactions`: `UNIQUE (provider, provider_payment_id)`.
3. `subscriptions`: Partial unique index `UNIQUE (payment_order_id) WHERE payment_order_id IS NOT NULL` prevents duplicate entitlement grants per order.
4. `quota_usage`: `UNIQUE (user_id, feature_key, period_start)` + pessimistic lock (`FOR UPDATE`) during reservation/consumption/release.
5. `quota_reservations`: `UNIQUE (user_id, feature_key, idempotency_key)` prevents double-charging retries.
6. `webhook_events`: `UNIQUE (provider, provider_event_id)` enforces webhook idempotency.
7. `ai_usage_records`: `UNIQUE (usage_id)` enforces usage ingestion idempotency.
8. `scheduled_job_executions`: `UNIQUE (job_name, execution_key)` + lease/lock columns prevent multi-instance duplicate runs on Render.
