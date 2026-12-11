# TalentPrep Payment Service

**Port:** `8084` | **Stack:** Java 17, Spring Boot 4.1.0, Spring Data JPA, Flyway, PostgreSQL, Razorpay Orders & Webhooks

`Payment-Service` manages TalentPrep's Razorpay billing, 30-day fixed-term subscription plans (`FREE`, `PRO`, `PRO_PLUS`), atomic monthly feature quotas (`RESUME_UPLOAD`, `INTERVIEW_SESSION`), AI token usage metering, versioned internal AI cost accounting, durable outbox synchronization to `Authentication-Service`, and restart-safe scheduled workers.

## Documentation Index
- [PRD v1.1](docs/PAYMENT_SERVICE_PRD.md)
- [System Architecture](docs/PAYMENT_SERVICE_ARCHITECTURE.md)
- [Database Schema & Migrations](docs/PAYMENT_SERVICE_DATABASE_SCHEMA.md)
- [API Contract](docs/PAYMENT_SERVICE_API_CONTRACT.md)
- [Webhook & Test-Mode Contract](docs/PAYMENT_SERVICE_WEBHOOK_CONTRACT.md)
- [Scheduled Jobs](docs/PAYMENT_SERVICE_SCHEDULED_JOBS.md)
- [AI Usage & Cost Accounting](docs/AI_USAGE_AND_COST_ACCOUNTING.md)
- [Service Integration Contract](docs/SERVICE_INTEGRATION_CONTRACT.md)
- [Frontend Billing Flow](docs/FRONTEND_BILLING_FLOW.md)
- [Deployment Guide](docs/PAYMENT_SERVICE_DEPLOYMENT.md)
- [Testing Guide](docs/PAYMENT_SERVICE_TESTING.md)

## Quick Local Run
```bash
./mvnw.cmd test
./mvnw.cmd spring-boot:run
```

## Admin & Platform Extensions
- **Admin Endpoints (`/api/admin/billing/**`):**
  - Reuses existing overview, user billing lookup, grant/extend/revoke, refund, transactions, AI usage report/records, webhooks, jobs, plan config, and audit-logs endpoints.
  - Added `GET /api/admin/billing/subscriptions` (paginated filterable subscriptions), `GET /api/admin/billing/analytics` (date-ranged revenue, conversion, AI cost, plus internal-token-authenticated Resume & Interview activity summaries), `GET /api/admin/billing/transactions/export` (CSV export), and `GET`/`PUT /api/admin/billing/settings` (`platform_settings` persistence + audit logging).
  - `PUT /api/admin/billing/plans/{planCode}` now records immutable `AdminAuditLog` entries.
- **Database Migration & Seeding:**
  - `V2__admin_platform_settings_and_seed.sql` + `PaymentSeedInitializer` create `platform_settings` and idempotently seed `FREE`/`PRO`/`PRO_PLUS` plans and baseline `model_pricing` rows.
- **Cross-Service Activity Security:**
  - `ActivityServiceInternalClient` fetches aggregate/user summaries from `Resume-RAG-Service` and `interview-service` over `/internal/admin/**` authenticated via `X-Internal-Service-Name: payment-service` and `X-Internal-Service-Token` (`PAYMENT_INTERNAL_SERVICE_TOKEN`).
- **Usage Batch Scheduling & Ledger Accounting:**
  - `UsageJobSchedulingService` (an internal business service inside `Payment-Service`, not a separate microservice) durably persists upstream-calculated AI usage records from `Resume-RAG-Service` and `Interview-Service`, creates and schedules `usage_batches` / `usage_batch_items`, posts idempotent `ai_cost_ledger` entries under PostgreSQL lease locks, and enqueues retry-safe `USAGE_SYNC` outbox events to `Authentication-Service`.
  - Migration `V3__usage_batches_and_ledger.sql` adds `usage_batches`, `usage_batch_items`, `ai_cost_ledger`, and enriched columns/indexes on `ai_usage_records`.
