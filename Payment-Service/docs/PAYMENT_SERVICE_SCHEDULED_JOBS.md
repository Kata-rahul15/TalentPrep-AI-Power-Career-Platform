# TalentPrep Payment Service — Production Scheduled Jobs

## 1. Architecture for Render Multi-Instance & Cold-Start Safety
- All job executions are coordinated inside `Payment-Service` through PostgreSQL table `scheduled_job_executions` (`UNIQUE (job_name, execution_key)`) with `locked_by` and `lease_until` timestamps.
- Usage batch creation, scheduling, and processing are implemented by the internal business service `UsageJobSchedulingService` (no separate Job Scheduling microservice).
- Startup recovery (`@EventListener(ApplicationReadyEvent.class)`) immediately sweeps pending outbox events, unbatched/unprocessed usage batches, and expired subscriptions after restarts or cold starts.
- Each scheduled worker runs independently; exceptions in one job never block unrelated jobs.

## 2. Job Inventory & Cadence
| Job Name | Cadence | Responsibility |
|---|---|---|
| `OUTBOX_DELIVERY` | Every 10s (`talentprep.jobs.outbox-interval-ms`) | Pushes pending entitlement (`SUBSCRIPTION`) and usage (`USAGE_SYNC`) events to Auth Service with exponential backoff up to `DEAD_LETTER`. |
| `USAGE_BATCH_SCHEDULING` | Every 15s (`talentprep.jobs.usage-batch-schedule-interval-ms`) | Groups unbatched `RECEIVED` `ai_usage_records` by `source_service` into durable `usage_batches` (`SCHEDULED`) and `usage_batch_items`. |
| `USAGE_BATCH_PROCESSING` | Every 10s (`talentprep.jobs.usage-batch-process-interval-ms`) | Claims `SCHEDULED`/`RETRY_PENDING` batches with lease locking, posts idempotent `ai_cost_ledger` rows, enqueues Auth usage sync outbox events, and handles exponential retry backoff. |
| `USAGE_RECONCILIATION` | Every 60s (`talentprep.jobs.usage-reconciliation-interval-ms`) | Recovers expired `PROCESSING` batch leases, schedules orphaned records, requeues `DEAD_LETTER` outbox events, and alerts on `UNPRICED` records. |
| `WEBHOOK_RETRY_RECOVERY` | Every 60s | Retries deferred `RETRY_SCHEDULED` webhooks (e.g., webhook arrived before order commit). |
| `PAYMENT_RECONCILIATION` | Every 5m | Queries Razorpay `/orders/{id}/payments` for stuck `CREATED`/`PENDING`/`PROCESSING` orders. |
| `STALE_CLEANUP` | Every 5m | Cancels expired `CREATED` orders and releases expired `RESERVED` quota locks. |
| `SUBSCRIPTION_EXPIRATION` | Every 15m | Marks elapsed `ACTIVE` subscriptions as `EXPIRED`, downgrades to `FREE`, enqueues outbox events. |
| `DAILY_USAGE_AGGREGATION` | Daily `00:15 UTC` | Idempotently rebuilds `ai_usage_daily_aggregates` per user, service, provider, and model. |
