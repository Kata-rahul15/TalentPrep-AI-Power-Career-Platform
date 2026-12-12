# TalentPrep Payment Service

**Razorpay Billing, Subscription Entitlements, Quota Enforcement & AI Usage Accounting | Java 17 | Spring Boot**

The **Payment Service** is the billing, subscription, quota, and AI usage-accounting microservice of [TalentPrep](https://github.com/Kata-rahul15/TalentPrep-Microservices), an AI-powered, microservices-based career platform.

Built with Java 17, Spring Boot 4.1.0, Spring Data JPA, Flyway, PostgreSQL, and Razorpay Orders & Webhooks, it manages 30-day fixed-term subscription plans (`FREE`, `PRO`, `PRO_PLUS`), atomic monthly feature quotas (`RESUME_UPLOAD`, `INTERVIEW_SESSION`), payment order creation and verification, webhook processing, durable AI usage batch persistence and ledger posting, outbox synchronization with Authentication-Service, administrative billing controls, and restart-safe scheduled background jobs.

## Key Features

### 1. Razorpay Payment Integration & Checkout Reliability

Manages end-to-end payment processing with Razorpay Orders API and Checkout verification.

- **Payment Order Creation:** Creates Razorpay orders for paid plans (`PRO`, `PRO_PLUS`) with mandatory `Idempotency-Key` headers and deterministic receipts (`tp_...`).
- **Duplicate Payment Protection:** Claims `(user_id, idempotency_key)` in PostgreSQL under per-(user, key) striped locks and `FOR UPDATE` locking, rejecting mismatched payloads (`409 IDEMPOTENCY_KEY_CONFLICT`) and reconciling uncertain Razorpay timeouts via receipt lookup before issuing a new provider order.
- **Payment Verification:** Validates Razorpay checkout signatures (`HMAC-SHA256(orderId + "|" + paymentId, keySecret)`) and verifies payment capture status directly with Razorpay before granting subscription access.
- **Payment Failure & Checkout Dismissal Handling:** Supports explicit checkout dismissal (`POST /api/payments/{paymentOrderId}/cancel`) and manual order reconciliation (`POST /api/payments/{paymentOrderId}/reconcile`) by checking Razorpay order payments first—upgrading captured payments to `SUCCEEDED`, preserving uncertain states, and cancelling only when no successful payment exists.
- **Test & Live Modes:** Distinguishes `LIVE`, `TEST` (`rzp_test_*`), and `DUMMY` (local/test profile only) payment modes, excluding `TEST`/`DUMMY` volume from live revenue figures.
- **Refunds:** Supports administrator-initiated Razorpay refunds (`POST /api/payments/refunds`) and automatically revokes paid subscriptions on full refund.

### 2. Webhook Processing & Crash Recovery

Processes asynchronous Razorpay lifecycle events securely and idempotently.

- **Signature Verification:** Verifies `X-Razorpay-Signature` via constant-time `HMAC-SHA256` against the exact raw request body bytes using `RAZORPAY_WEBHOOK_SECRET`.
- **Event Deduplication & Lease Locking:** Claims events under `UNIQUE(provider, provider_event_id)` with `PROCESSING` lease locks (`locked_by`, `processing_started_at`, `processing_lease_until`) so concurrent or repeated deliveries never double-activate subscriptions.
- **Supported Events:** Handles `payment.authorized`, `payment.captured`, `order.paid`, `payment.failed`, `refund.created`, `refund.processed`, and `refund.failed`.
- **Retry & Manual Replay:** Schedules bounded exponential backoff retries (`RETRY_SCHEDULED` -> `FAILED`), recovers expired leases on startup/schedule, and allows admins to inspect and manually replay failed events.

### 3. Subscription & Plan Lifecycle Management

Governs user entitlements without hidden auto-renewals.

- **30-Day Fixed-Term Plans:** Supports `FREE` (assigned by default), `PRO`, and `PRO_PLUS` plans seeded idempotently via `PaymentSeedInitializer` and `V2__admin_platform_settings_and_seed.sql`.
- **Lifecycle States:** Tracks subscriptions across `ACTIVE`, `EXPIRED`, `REVOKED`, and `CANCELLED` states, incrementing `entitlement_version` on every transition.
- **User Cancellation & Expiration:** Allows users to cancel active subscriptions (downgrading to `FREE`) and automatically expires elapsed subscriptions via scheduled background jobs.
- **Outbox Synchronization:** Enqueues deterministic `SUBSCRIPTION` outbox events (`sub-act-<orderId>`) to synchronize plan entitlements to `Authentication-Service`.

### 4. Atomic Monthly Feature Quotas

Prevents concurrent over-consumption of metered platform actions across microservices.

- **Quota Lifecycle:** Manages monthly `RESUME_UPLOAD` and `INTERVIEW_SESSION` quotas through `RESERVED` -> `CONSUMED` | `RELEASED` | `EXPIRED` transitions.
- **Concurrency Safety:** Uses `UNIQUE(user_id, feature_key, period_start)` with pessimistic `FOR UPDATE` row locking and idempotent `quota_reservations` keys (`429 QUOTA_EXCEEDED` when exhausted).

### 5. AI Usage Tracking & Cost Accounting

Ingests and accounts for token usage and provider costs reported by `Resume-RAG-Service` and `Interview-Service`.

- **Idempotent Batch Ingestion:** Accepts usage records via `POST /internal/payments/usage` and `POST /internal/payments/usage/batch` (`202 Accepted`), deduplicated by `usage_id`.
- **Validation & Accounting Boundary:** Upstream services own token capture and `BigDecimal` cost calculation (`AiCostCalculationService`); `UsageJobSchedulingService` validates incoming monetary amounts, groups records into `usage_batches`, posts idempotent `ai_cost_ledger` rows, and syncs user usage deltas to `Authentication-Service`.
- **User Usage Views:** Exposes current billing-cycle AI spend (USD + configurable INR conversion via `USD_TO_INR_RATE`), 5-category spending breakdowns (`RESUME_ANALYSIS`, `CAREER_AGENT`, `INTERVIEW_AI`, `RESUME_EMBEDDINGS`, `OTHER_AI_OPERATIONS`), daily trends, and filterable usage history.

### 6. Scheduled Background Processing

Coordinates durable, restart-safe background workers across multi-instance deployments using PostgreSQL lease locks (`scheduled_job_executions`) and `ApplicationReadyEvent` startup recovery sweeps.

### 7. Billing & Administrative Operations

Provides a full administrative API under `/api/admin/billing/**`:

- Live revenue, test-mode volume, AI spend, subscription, and operational alert overviews.
- Enriched user billing lookup (proxying `Authentication-Service` internal directory).
- Manual subscription grant (`ADMIN_GRANTED`, `PROMOTIONAL`), extension, and revocation with mandatory audit reasons.
- Transaction filtering and CSV export (`/transactions/export`).
- Cross-service platform analytics combining billing, AI cost, and internal Resume/Interview activity summaries.
- Plan quota/pricing management (`PUT /api/admin/billing/plans/{planCode}`), platform controls (`registrationEnabled`, `checkoutEnabled`, `maintenanceMode`, `aiMonthlyCostAlertUsd`), webhook replay, manual job triggers, and immutable `AdminAuditLog` records.

## Role in TalentPrep Architecture

The Payment Service runs on port `8084` behind the [API Gateway](../api-gateway/README.md) and isolates all payment, subscription, quota, and AI ledger persistence inside its PostgreSQL `payment` schema.

```mermaid
flowchart TB
    Browser["React 19 Frontend (:5173)<br/>Plans · Checkout · Usage · Admin"]
    Gateway["API Gateway (:8080)<br/>JWT Cookie Auth · CSRF · Role Enforcement"]
    Payment["Payment-Service (:8084)<br/>Razorpay · Subscriptions · Quotas · UsageJobSchedulingService"]
    Auth["Authentication-Service (:8081)<br/>Entitlement & Usage Sync · Directory · Stats"]
    Resume["Resume-RAG-Service (:8082)<br/>Quota Enforcement · AiCostCalculationService"]
    Interview["Interview-Service (:8083)<br/>Quota Enforcement · AiCostCalculationService"]
    PaymentDB[("PostgreSQL (payment schema)")]
    Razorpay["Razorpay Orders & Webhooks API"]

    Browser -->|"HTTPS REST"| Gateway
    Razorpay -->|"POST /api/payments/webhooks/razorpay<br/>(HMAC-SHA256 Raw Body)"| Gateway
    Gateway -->|"/api/payments/**, /api/subscriptions/**,<br/>/api/billing/**, /api/admin/billing/**"| Payment

    Payment --> PaymentDB
    Payment -->|"RestClient + Basic Auth / HMAC"| Razorpay
    Payment -->|"Outbox Push & Admin Queries<br/>(/api/auth/internal/**)"| Auth
    Payment -.->|"Internal Admin Activity Summary<br/>(/internal/admin/**)"| Resume
    Payment -.->|"Internal Admin Activity Summary<br/>(/internal/admin/**)"| Interview

    Resume -->|"Quota Reserve/Consume & Usage Batch<br/>(/internal/payments/**)"| Payment
    Interview -->|"Quota Reserve/Consume & Usage Batch<br/>(/internal/payments/**)"| Payment
```

**Core integrations:**

- **API Gateway:** Routes client billing, subscription, webhook, and admin requests, validates JWT cookies, enforces `ROLE_ADMIN` on `/api/admin/**` and `/api/payments/refunds`, blocks external access to `/internal/**`, and monitors service readiness via `/health`.
- **Razorpay:** Creates payment orders, verifies payment statuses, processes refunds, and delivers signed webhook events.
- **Authentication-Service:** Receives idempotent entitlement (`/api/auth/internal/entitlements/sync`) and AI usage (`/api/auth/internal/usage/sync`) updates via outbox delivery; provides user directory, registration stats, and registration-toggle endpoints for admin operations.
- **Resume-RAG-Service & Interview-Service:** Call `/internal/payments/**` for atomic quota enforcement and AI usage batch ingestion; serve `/internal/admin/**` activity summaries to `ActivityServiceInternalClient` for admin analytics.
- **PostgreSQL (`payment` schema):** Managed with Flyway (`V1`–`V6`), storing plans, orders, transactions, subscriptions, entitlements, quotas, AI usage records, batches, cost ledgers, webhooks, outbox events, job locks, settings, and audit logs.

## REST API Reference

Client and admin endpoints are routed through the API Gateway. Internal endpoints (`/internal/payments/**`) are blocked at the Gateway and accessible only via service-to-service credentials.

### Health and Readiness

| Method | Endpoint | Authentication | Description |
|---|---|---|---|
| GET | `/health` | Public | Basic service health check (`{"status":"UP","service":"payment-service"}`) |
| GET | `/health/ready` | Public | Readiness check (`503` while startup recovery is running, `200` when ready) |
| GET | `/actuator/health` | Public | Spring Boot Actuator health & readiness probes (`readinessState`, `db`, `startupRecovery`) |

### Public & Client Billing Endpoints

| Method | Endpoint | Authentication | Request / Query | Response Description |
|---|---|---|---|---|
| GET | `/api/payments/plans` (alias `/api/billing/plans`) | Public | — | Active subscription plans (`FREE`, `PRO`, `PRO_PLUS`) with limits and INR pricing |
| GET | `/api/payments/config` (alias `/api/billing/config`) | Public | — | Checkout configuration (`defaultProvider`, `razorpayEnabled`, `testMode`, `paymentMode`, public `keyId`, `dummyAllowed`, banner text) |
| GET | `/api/payments/billing` (aliases `/api/billing/overview`, `/api/subscriptions/current`) | Authenticated User | — | Active entitlement, subscription period, test-mode flag, and live quota balances |
| POST | `/api/payments/orders` | Authenticated User | Header: `Idempotency-Key`; Body: `{ "planCode": "PRO", "provider": "RAZORPAY" }` | `201 Created` with `paymentOrderId`, `providerOrderId`, `amountMinor`, `currency`, `status`, and checkout payload |
| POST | `/api/payments/verify` | Authenticated User | Body: `{ "paymentOrderId", "provider?", "providerOrderId", "providerPaymentId", "signature" }` | Verifies Razorpay signature and payment capture status; activates 30-day subscription |
| GET | `/api/payments/{paymentOrderId}` | Authenticated User | Path: `paymentOrderId` (UUID) | Order status (enforces `user_id` ownership) |
| POST | `/api/payments/{paymentOrderId}/cancel` | Authenticated User | Optional Body: `{ "reason" }` | Safely cancels checkout if no payment was captured; upgrades to `SUCCEEDED` if already paid |
| POST | `/api/payments/{paymentOrderId}/reconcile` | Authenticated User | Path: `paymentOrderId` (UUID) | Reconciles uncertain `PENDING`/`PROCESSING` order against Razorpay |
| GET | `/api/payments/history` (alias `/api/billing/history`) | Authenticated User | Query: `page`, `size`, `status` | Paginated `PaymentTransactionResponse` history |
| GET | `/api/payments/usage` (alias `/api/billing/usage`) | Authenticated User | — | Current billing-cycle quotas, USD/INR AI cost estimate, 5-category spending breakdown, and daily trends |
| GET | `/api/payments/usage/history` (alias `/api/billing/usage/history`) | Authenticated User | Query: `page`, `size`, `feature`, `fromDate`, `toDate` | Paginated itemized `AiUsageRecordResponse` rows with token counts and cost breakdown |
| POST | `/api/payments/subscriptions/cancel` (alias `/api/subscriptions/cancel`) | Authenticated User | — | Cancels active paid subscription, downgrades to `FREE`, and enqueues Auth outbox sync |

### Webhook Endpoints

| Method | Endpoint | Authentication | Headers / Body | Response Description |
|---|---|---|---|---|
| POST | `/api/payments/webhooks/razorpay` | Razorpay HMAC (`X-Razorpay-Signature`) | Headers: `X-Razorpay-Signature`, `X-Razorpay-Event-Id`; Raw JSON body | Verifies raw-body signature and processes event idempotently (`{"status":"PROCESSED"}` etc.) |
| POST | `/api/payments/webhooks/dummy` | Dummy signature (local/test only) | Headers: `X-Dummy-Signature`, `X-Dummy-Event-Id`; Raw JSON body | Processes local/test dummy webhook events when enabled |

### Admin Billing & Platform Endpoints

All `/api/admin/billing/**` endpoints and `/api/payments/refunds` require a valid JWT with `ROLE_ADMIN` (`X-Authenticated-User-Role: ADMIN` or `ROLE_ADMIN`).

| Method | Endpoint | Purpose | Request / Query | Response Description |
|---|---|---|---|---|
| GET | `/api/admin/billing/overview` | Platform financial & operational overview | — | Live net revenue, test/dummy volume, payment/webhook/job/outbox counts, AI spend, subscription & Auth stats |
| GET | `/api/admin/billing/users` | Search enriched user billing directory | Query: `query` | Auth user records enriched with active billing overview and subscription ID |
| GET | `/api/admin/billing/users/{userId}` | Detailed user billing view | Path: `userId` (UUID) | User billing overview, subscriptions, transactions, AI usage summary & records |
| POST | `/api/admin/billing/subscriptions/grant` | Grant subscription to user | Body: `{ "userId", "planCode", "durationDays", "source?", "reason" }` | Creates active `ADMIN_GRANTED` or `PROMOTIONAL` subscription & audit log |
| POST | `/api/admin/billing/subscriptions/{subscriptionId}/extend` | Extend active subscription period | Body: `{ "extendDays?", "reason" }` | Extends `currentPeriodEnd`, updates entitlement & logs audit event |
| POST | `/api/admin/billing/subscriptions/{subscriptionId}/revoke` | Revoke active subscription | Body: `{ "reason" }` | Revokes subscription, downgrades to `FREE`, syncs Auth & logs audit event |
| GET | `/api/admin/billing/subscriptions` | List subscriptions | Query: `status`, `planCode`, `source`, `userId`, `page`, `size` | Paginated `Subscription` list |
| GET | `/api/admin/billing/transactions` | List payment transactions | Query: `mode`, `status`, `query`, `page`, `size` | Paginated `PaymentTransactionResponse` list |
| GET | `/api/admin/billing/transactions/export` | Export transactions as CSV | Query: `mode`, `status`, `query` | `text/csv` attachment (`talentprep-transactions.csv`) |
| POST | `/api/payments/refunds` | Issue Razorpay refund | Body: `{ "paymentTransactionId", "amountMinor?", "reason" }` | Initiates provider refund; revokes subscription on full refund |
| GET | `/api/admin/billing/analytics` | Cross-service platform analytics | Query: `range` (`30d`), `from`, `to` | Revenue, conversion, AI cost trends + Resume & Interview activity summaries |
| GET | `/api/admin/billing/usage/report` | Aggregated AI usage & cost report | — | Aggregate token & USD cost breakdown across models and services |
| GET | `/api/admin/billing/usage/records` | List raw AI usage records | Query: `page`, `size` | Paginated `AiUsageRecordResponse` list |
| GET | `/api/admin/billing/webhooks` | Inspect webhook events | Query: `status`, `page`, `size` | Paginated `WebhookEvent` records |
| POST | `/api/admin/billing/webhooks/{webhookEventId}/retry` | Manually replay failed webhook | Path: `webhookEventId` (UUID) | Re-executes webhook transition and returns updated `WebhookEvent` |
| GET | `/api/admin/billing/jobs` | Inspect scheduled job executions | Query: `page`, `size` | Paginated `ScheduledJobExecution` history |
| POST | `/api/admin/billing/jobs/{jobName}/trigger` | Manually trigger a background job | Path: `jobName` (e.g., `OUTBOX_DELIVERY`, `USAGE_BATCH_SCHEDULING`, `USAGE_BATCH_PROCESSING`, `USAGE_RECONCILIATION`, `AI_TOKEN_COST_CALCULATION`, `PAYMENT_RECONCILIATION`, `SUBSCRIPTION_EXPIRATION`, `WEBHOOK_RETRY_RECOVERY`, `DAILY_USAGE_AGGREGATION`) | `{"jobName": "...", "processedCount": N}` |
| GET | `/api/admin/billing/plans` | List all configured plans | — | List of `PlanResponse` |
| PUT | `/api/admin/billing/plans/{planCode}` | Update plan pricing, duration & quotas | Body: `{ "name", "description?", "amountMinor", "durationDays", "featureLimits", "active" }` | Updated `PlanResponse` + immutable `AdminAuditLog` entry |
| GET | `/api/admin/billing/audit-logs` | Inspect admin billing audit logs | Query: `query`, `action`, `targetUserId`, `page`, `size` | Paginated `AdminAuditLog` entries |
| GET | `/api/admin/billing/settings` | Read platform settings | — | `registrationEnabled`, `maintenanceMode`, `aiMonthlyCostAlertUsd`, `checkoutEnabled` |
| PUT | `/api/admin/billing/settings` | Update platform settings | Body: `Map<String, Object>` of setting keys | Persists settings, syncs registration toggle to Auth Service, logs audit |

### Internal Service-to-Service Endpoints

Protected by `InternalServiceAuthenticationFilter` (`X-Internal-Service-Name` in `PAYMENT_ALLOWED_CALLERS` + constant-time `X-Internal-Service-Token`).

| Method | Endpoint | Purpose | Request Body / Path | Response Description |
|---|---|---|---|---|
| POST | `/internal/payments/usage` | Ingest single AI usage record | `IngestUsageRequest` | `202 Accepted` (`{"usageId": "...", "status": "ACCEPTED" | "DUPLICATE"}`) |
| POST | `/internal/payments/usage/batch` | Ingest batch of AI usage records | `BatchUsageRequest` | `202 Accepted` (`UsageIngestionResponse` with accepted/duplicate counts) |
| GET | `/internal/payments/entitlements/{userId}` | Fetch user's effective entitlement | Path: `userId` (UUID) | `EntitlementSnapshotResponse` (plan, status, version, limits, expiry) |
| POST | `/internal/payments/quotas/reserve` | Reserve monthly feature quota | `ReserveQuotaRequest` | `QuotaReservationResponse` (`RESERVED`), or `429 QUOTA_EXCEEDED` |
| POST | `/internal/payments/quotas/consume` | Finalize reserved quota | `FinalizeQuotaRequest` | `QuotaReservationResponse` (`CONSUMED`) |
| POST | `/internal/payments/quotas/release` | Release reserved quota on failure | `FinalizeQuotaRequest` | `QuotaReservationResponse` (`RELEASED`) |

## Technology Stack

| Category | Technology |
|---|---|
| Language | Java 17 |
| Backend Framework | Spring Boot 4.1.0 |
| Web & HTTP Client | Spring WebMVC, Spring `RestClient` |
| Validation & Monitoring | Spring Validation, Spring Boot Actuator |
| Persistence | Spring Data JPA, Hibernate (PostgreSQL 17 dialect, `payment` schema) |
| Database Migrations | Flyway (`flyway-database-postgresql`) |
| Database | PostgreSQL (H2 in-memory for test suite) |
| Payment Gateway | Razorpay Orders & Webhooks REST API |
| Background Processing | Spring `@Scheduled` + PostgreSQL lease locks |
| Utilities | Lombok, Jackson |
| Build Tool | Maven Wrapper |
| Deployment Runtime | Docker multi-stage build, Eclipse Temurin 17 JRE with AppCDS |

## Project Structure

```text
Payment-Service/
├── Dockerfile
├── pom.xml
├── docs/
│   ├── AI_USAGE_AND_COST_ACCOUNTING.md
│   ├── FRONTEND_BILLING_FLOW.md
│   ├── PAYMENT_SERVICE_API_CONTRACT.md
│   ├── PAYMENT_SERVICE_ARCHITECTURE.md
│   ├── PAYMENT_SERVICE_DATABASE_SCHEMA.md
│   ├── PAYMENT_SERVICE_DEPLOYMENT.md
│   ├── PAYMENT_SERVICE_PRD.md
│   ├── PAYMENT_SERVICE_SCHEDULED_JOBS.md
│   ├── PAYMENT_SERVICE_TESTING.md
│   ├── PAYMENT_SERVICE_WEBHOOK_CONTRACT.md
│   └── SERVICE_INTEGRATION_CONTRACT.md
└── src/
    ├── main/
    │   ├── java/com/talentprep/payment/
    │   │   ├── PaymentServiceApplication.java
    │   │   ├── client/          # AuthServiceInternalClient, ActivityServiceInternalClient
    │   │   ├── config/          # Properties, RestClient, PaymentSeedInitializer
    │   │   ├── controller/      # PaymentController, AdminBillingController, InternalPaymentController, WebhookController, HealthController
    │   │   ├── dto/             # request/, response/, internal/ DTOs
    │   │   ├── entity/          # JPA entities & enums/
    │   │   ├── exception/       # Domain exceptions & global handler
    │   │   ├── job/             # BillingScheduledJobs
    │   │   ├── provider/        # PaymentProviderStrategy, PaymentProviderFactory, razorpay/, dummy/, model/
    │   │   ├── repository/      # Spring Data JPA repositories (pessimistic locks & queries)
    │   │   ├── security/        # GatewayIdentityFilter, GatewayIdentityHelper, InternalServiceAuthenticationFilter
    │   │   └── service/         # Payment, Webhook, Subscription, Quota, Plan, Usage, UsageJobScheduling, Reconciliation, Outbox, AdminBilling, ScheduledJob
    │   └── resources/
    │       ├── application.yml
    │       └── db/
    │           ├── migration/   # V1..V5 Flyway migrations
    │           └── vendor/postgresql/ # V6__reconcile_foreign_keys.sql
    └── test/
        ├── java/com/talentprep/payment/
        └── resources/application-test.yml
```

## Configuration

The service is configured via environment variables in `src/main/resources/application.yml`. Never commit real credentials or secrets.

| Variable | Description | Default |
|---|---|---|
| `PORT` | HTTP server port | `8084` |
| `SPRING_PROFILES_ACTIVE` | Active Spring profile (`local`, `prod`, `test`) | `local` |
| `DB_URL` | PostgreSQL JDBC URL | `jdbc:postgresql://localhost:5432/talentprep_payments` |
| `DB_USERNAME` | PostgreSQL username | `postgres` |
| `DB_PASSWORD` | PostgreSQL password | `postgres` |
| `JPA_DDL_AUTO` | Hibernate DDL mode | `none` |
| `PAYMENT_DEFAULT_PROVIDER` | Default payment provider | `RAZORPAY` |
| `ALLOW_DUMMY_PROVIDER` | Enable dummy provider (`local`/`test` only; keep `false` in prod) | `false` |
| `USD_TO_INR_RATE` | Display conversion rate for user AI cost summaries | `85.00` |
| `RAZORPAY_ENABLED` | Enable Razorpay integration | `true` |
| `RAZORPAY_MODE` | `TEST` or `LIVE` | `TEST` |
| `RAZORPAY_BASE_URL` | Razorpay API base URL | `https://api.razorpay.com/v1` |
| `RAZORPAY_KEY_ID` | Razorpay key ID (`rzp_test_...` or `rzp_live_...`) | Empty |
| `RAZORPAY_KEY_SECRET` | Razorpay secret key | Empty |
| `RAZORPAY_WEBHOOK_SECRET` | Razorpay webhook HMAC-SHA256 secret | Empty |
| `PAYMENT_INTERNAL_SERVICE_TOKEN` | Shared token authenticating `/internal/payments/**` callers | Empty |
| `PAYMENT_ALLOWED_CALLERS` | Allowed `X-Internal-Service-Name` values | `auth-service,resume-rag-service,interview-service` |
| `AUTH_SERVICE_URL` | Authentication-Service base URL | `http://localhost:8081` |
| `AUTH_INTERNAL_SERVICE_TOKEN` | Shared token for calling `/api/auth/internal/**` | Empty |
| `RESUME_SERVICE_URL` | Resume-RAG-Service base URL (for admin analytics) | `http://localhost:8082` |
| `INTERVIEW_SERVICE_URL` | Interview-Service base URL (for admin analytics) | `http://localhost:8083` |
| `JOBS_ENABLED` | Enable `@Scheduled` workers and startup recovery | `true` |
| `HOSTNAME` | Instance identifier stored in job/batch lease locks | `payment-instance` |
| `JOB_LOCK_LEASE_SECONDS` | Lease lock duration for scheduled jobs | `120` |

Additional tuning properties for Razorpay retries, Hikari pool sizing, outbox intervals, usage batch intervals/concurrency, and webhook retry backoff are exposed in `src/main/resources/application.yml`.

## Database & Migrations

`Payment-Service` uses PostgreSQL with the dedicated `payment` schema and Flyway migrations (`baseline-on-migrate: true`, `baseline-version: 4`, `validate-on-migrate: true`):

| Migration | Purpose |
|---|---|
| `V1__init_payment_schema.sql` | Core billing tables: `plans`, `billing_profiles`, `payment_orders`, `payment_transactions`, `subscriptions`, `subscription_entitlements`, `quota_usage`, `quota_reservations`, `credit_ledger`, `model_pricing`, `ai_usage_records`, `ai_usage_daily_aggregates`, `webhook_events`, `outbox_events`, `scheduled_job_executions`, `admin_audit_logs` |
| `V2__admin_platform_settings_and_seed.sql` | `platform_settings` table and baseline `FREE` / `PRO` / `PRO_PLUS` plans and `model_pricing` seed data |
| `V3__usage_batches_and_ledger.sql` | `usage_batches`, `usage_batch_items`, `ai_cost_ledger`, and enriched batch/cost columns & indexes on `ai_usage_records` |
| `V4__payment_reliability.sql` | Order `receipt` and `provider_call_attempted` timeout recovery columns, plus webhook `processing_started_at`, `processing_lease_until`, and `locked_by` lease columns |
| `V5__reconcile_constraints_and_indexes.sql` | Constraint and index reconciliation |
| `V6__reconcile_foreign_keys.sql` | PostgreSQL-specific foreign key reconciliation (`db/vendor/postgresql`) |

Key database invariants include `UNIQUE (user_id, idempotency_key)` on `payment_orders`, partial `UNIQUE (payment_order_id) WHERE payment_order_id IS NOT NULL` on `subscriptions`, `UNIQUE (provider, provider_event_id)` on `webhook_events`, `UNIQUE (usage_id)` on `ai_usage_records` and `ai_cost_ledger`, and `UNIQUE (job_name, execution_key)` on `scheduled_job_executions`.

## Scheduled Processing & AI Usage Accounting

`Payment-Service` separates synchronous request handling from asynchronous background reconciliation and accounting:

- **Synchronous Operations:** Checkout order creation (`POST /api/payments/orders`), payment verification (`POST /api/payments/verify`), checkout cancellation/reconciliation, and atomic quota reserve/consume/release (`FOR UPDATE`) execute synchronously during HTTP requests.
- **Asynchronous Operations:** Outbox syncing to `Authentication-Service`, AI usage batch scheduling/ledger posting, delayed webhook retries, stale order/quota cleanup, Razorpay pending-order reconciliation, subscription expiration, and daily usage aggregation run asynchronously via `BillingScheduledJobs` and `UsageJobSchedulingService`.

### Scheduled Jobs Inventory

| Job Name | Default Cadence | Responsibility |
|---|---|---|
| `OUTBOX_DELIVERY` | Every 10s | Pushes pending `SUBSCRIPTION` and `USAGE_SYNC` outbox events to `Authentication-Service` with exponential backoff up to `DEAD_LETTER` |
| `USAGE_BATCH_SCHEDULING` | Every 15s | Groups unbatched `RECEIVED` `ai_usage_records` by `source_service` into `usage_batches` (`SCHEDULED`) and `usage_batch_items` |
| `USAGE_BATCH_PROCESSING` | Every 10s | Claims `SCHEDULED`/`RETRY_PENDING` batches via `PESSIMISTIC_WRITE` lease locks, posts idempotent `ai_cost_ledger` rows, enqueues `USAGE_SYNC` outbox events, and applies exponential retry backoff |
| `USAGE_RECONCILIATION` | Every 60s | Recovers expired `PROCESSING` batch leases, schedules orphaned records, requeues `DEAD_LETTER` outbox events, and logs alerts for `UNPRICED` records |
| `WEBHOOK_RETRY_RECOVERY` | Every 60s | Retries deferred `RETRY_SCHEDULED` webhook events and expired `PROCESSING` webhook leases |
| `PAYMENT_RECONCILIATION` | Every 5m | Queries Razorpay `/orders/{id}/payments` for stuck `CREATED`, `PENDING`, or `PROCESSING` orders |
| `STALE_CLEANUP` | Every 5m | Cancels stale `CREATED` orders and releases expired `RESERVED` quota locks |
| `SUBSCRIPTION_EXPIRATION` | Every 15m | Marks elapsed `ACTIVE` subscriptions as `EXPIRED`, downgrades to `FREE`, and enqueues Auth sync events |
| `DAILY_USAGE_AGGREGATION` | Daily `00:15 UTC` | Rebuilds `ai_usage_daily_aggregates` per user, service, provider, and model |

On startup (`@EventListener(ApplicationReadyEvent.class)`), `BillingScheduledJobs` runs an asynchronous recovery sweep (`STARTUP_OUTBOX_RECOVERY`, `STARTUP_USAGE_BATCH_RECOVERY`, `STARTUP_EXPIRATION_SWEEP`, `STARTUP_WEBHOOK_RECOVERY`, `STARTUP_PAYMENT_RECONCILIATION`), exposed via `/health/ready`.

## Subscription Plans

Seeded idempotently by `PaymentSeedInitializer` with a 30-day fixed term (`MONTHLY` / `durationDays: 30`, currency `INR`):

| Plan Code | Name | Price (INR) | Resumes / Month | Interviews / Month | AI Agent Msgs / Month | Job Matches / Month |
|---|---|---:|---:|---:|---:|---:|
| `FREE` | Free | ₹0 (`0` minor) | 3 | 3 | 30 | 10 |
| `PRO` | Pro | ₹499 (`49900` minor) | 10 | 10 | 200 | 50 |
| `PRO_PLUS` | Pro Plus | ₹999 (`99900` minor) | 50 | 50 | 1,000 | 200 |

## Local Development

### Prerequisites

- Java 17+
- Maven (or included Maven Wrapper)
- PostgreSQL (create database `talentprep_payments`; Flyway creates the `payment` schema)
- Razorpay Test Mode API keys (`rzp_test_*`) for checkout and webhook testing
- Running `Authentication-Service` (optional for standalone API checks; required for outbox sync and admin user lookup)

### Clone Repository

```bash
git clone https://github.com/Kata-rahul15/TalentPrep-Microservices.git

cd TalentPrep-microservices/Payment-Service
```

### Configure Environment

Provide database, Razorpay, and internal-service environment variables (for example via `.env` or shell environment; never commit `.env`).

### Run Tests

```bash
./mvnw test
```

On Windows PowerShell:

```powershell
.\mvnw.cmd test
```

### Build

```bash
./mvnw clean package
```

### Run Locally

```bash
./mvnw spring-boot:run
```

The service listens on port `8084` by default.

## Docker & Render Deployment

The `Dockerfile` uses a multi-stage build with `eclipse-temurin:17-jdk` and `eclipse-temurin:17-jre-jammy`, extracting the Spring Boot JAR and pre-generating an AppCDS archive (`application.jsa`) for fast cold starts, and binds to `--server.port=${PORT:-8084}` for Render compatibility.

### Build Docker Image

```bash
docker build -t talentprep-payment-service .
```

### Run Docker Container

```bash
docker run -p 8084:8084 --env-file .env talentprep-payment-service
```

### Deployment Architecture

`Payment-Service` is deployed as an independent containerized service (Render-compatible) behind the **API Gateway** (`PAYMENT_SERVICE_URL`). Sibling services (`api-gateway`, `Resume-RAG-Service`, and `interview-service`) connect to it via their configured `PAYMENT_SERVICE_URL` and shared internal tokens (`PAYMENT_INTERNAL_SERVICE_TOKEN`, `AUTH_INTERNAL_SERVICE_TOKEN`). Because deployed hostnames are supplied via environment configuration rather than committed in source control, set `PAYMENT_SERVICE_URL` in the Gateway, Resume-RAG, and Interview service environments to the deployed `Payment-Service` URL.

## Security Considerations

- **Gateway Identity Boundary:** Client requests must pass through the API Gateway, which strips caller-supplied identity headers and injects `X-Authenticated-User-Id`, `X-Authenticated-User-Email`, and `X-Authenticated-User-Role`. `GatewayIdentityFilter` rejects requests missing a valid UUID identity and enforces `user_id` ownership on all user billing/order endpoints.
- **Admin Authorization:** `GatewayIdentityFilter` and `GatewayIdentityHelper.requireAdmin` require `ADMIN` / `ROLE_ADMIN` on `/api/admin/billing/**` and `/api/payments/refunds`, complementing the API Gateway's route-level admin guard.
- **Payment & Webhook Verification:** Checkout verification validates Razorpay `HMAC-SHA256` signatures and queries Razorpay's API before activating entitlements. Webhook ingestion validates `X-Razorpay-Signature` over the raw request body using `RAZORPAY_WEBHOOK_SECRET`.
- **Internal Service Authentication:** `/internal/payments/**` is blocked at the API Gateway (`403 Forbidden`) and protected by `InternalServiceAuthenticationFilter`, which validates `X-Internal-Service-Name` against `PAYMENT_ALLOWED_CALLERS` and compares `X-Internal-Service-Token` in constant time (`MessageDigest.isEqual`).
- **Secret Isolation:** `RAZORPAY_KEY_SECRET`, `RAZORPAY_WEBHOOK_SECRET`, and internal tokens are never returned by `/api/payments/config` or exposed to the React frontend.
- **Dummy Provider Guard:** `DummyPaymentStrategy` is restricted to `local` and `test` Spring profiles and requires `ALLOW_DUMMY_PROVIDER=true`.

## Additional Documentation

Detailed design and contract documents are available in `Payment-Service/docs/`:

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

## Related Components

| Component | Responsibility |
|---|---|
| [TalentPrep Monorepo](https://github.com/Kata-rahul15/TalentPrep-Microservices) | Backend microservices and shared project structure |
| [API Gateway](../api-gateway/README.md) | Routing, JWT/Redis validation, CSRF protection, and readiness monitoring |
| [Authentication Service](../Authentication-Service/README.md) | Registration, authentication, RBAC, admin user controls, and synced usage/entitlements |
| [Resume-RAG-Service](../Resume-RAG-Service/README.md) | Resume intelligence, RAG, Career Agent, job search, and AI cost calculation |
| [Interview Service](../interview-service/README.md) | AI interview sessions, coding evaluation, and AI cost calculation |
| [Frontend](../frontend/README.md) | React-based user and admin interface |

---

**Part of TalentPrep — An AI-Powered, Microservices-Based Career Platform.**
