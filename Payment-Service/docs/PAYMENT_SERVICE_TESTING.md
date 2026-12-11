# TalentPrep Payment Service — Testing & Verification Guide

## 1. Automated Test Suites

### Payment-Service (`./mvnw.cmd test`)
- `PaymentServiceApplicationTests`: Spring Boot context + Flyway V1/V2 + Hibernate schema validation (`ddl-auto: validate`).
- `PaymentFlowIntegrationTest`: Constant-time Razorpay HMAC-SHA256 verification, order idempotency & `409` conflict, duplicate verification, webhook idempotency, out-of-order `FAILED` webhook protection after `SUCCEEDED`, full refund + subscription revocation, and `DUMMY`/`STRIPE` profile guards.
- `QuotaAndSubscriptionIntegrationTest`: Free plan 3-upload & 3-interview caps (`429 QUOTA_EXCEEDED`), idempotent reservation retries, reservation release on internal failure, admin grant/extend/revoke + audit logs, and subscription expiration sweep.
- `UsageAndCostAccountingTest`: Usage batch deduplication (`usageId`), `TokenCostCalculator` `BigDecimal` math, versioned pricing preservation, missing pricing fallback, and daily aggregation.
- `ScheduledJobAndOutboxTest`: Lease-based duplicate job prevention, stale lease recovery, and outbox delivery retry.
- `PaymentSecurityMvcTest`: Gateway identity (`401`), Admin RBAC (`403` vs `200`), and internal token enforcement (`401` vs `202`).

### Existing Services & Frontend
- `api-gateway`: `./mvnw.cmd test` (including `X-Authenticated-User-Role` spoofing strip/injection and Razorpay webhook bypass tests).
- `Authentication-Service`: `./mvnw.cmd test -Dtest=InternalEntitlementSyncTest`.
- `Resume-RAG-Service`: `ResumeBillingAndUsageTest` + service unit tests.
- `interview-service`: `InterviewBillingAndUsageTest` + session/entitlement/follow-up unit tests.
- `frontend`: `npm run build` (`tsc -b && vite build`) + `node --test src/features/billing/__tests__/billing.test.mjs`.
