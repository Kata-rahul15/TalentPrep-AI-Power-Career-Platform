# TalentPrep Payment Service — Product Requirements Document (PRD v1.1)

**Version:** 1.1 (Razorpay V1 + Hybrid Quota & Usage Metering)  
**Status:** Approved for Implementation  
**Project:** TalentPrep AI-Powered Microservices Career Platform

---

## 1. Executive Summary

TalentPrep introduces **Payment-Service** (`:8084`), a dedicated Spring Boot microservice responsible for Razorpay payment processing, fixed-term subscription management, configurable feature quotas, AI token usage ingestion, internal AI cost accounting, durable outbox event delivery, reconciliation, and admin billing operations.

It integrates cleanly with existing services via the **API Gateway** (`:8080`) and authenticated internal HTTP APIs (`X-Internal-Service-Name` + `X-Internal-Service-Token`):
- **API Gateway (`:8080`)**: Routes `/api/payments/**`, `/api/subscriptions/**`, `/api/billing/**`, `/api/admin/billing/**`; strips client-spoofed headers; propagates `X-Authenticated-User-Id`, `X-Authenticated-User-Email`, and `X-Authenticated-User-Role`; exempts Razorpay webhooks from CSRF/JWT cookie checks while preserving raw request bodies.
- **Authentication-Service (`:8081`)**: Owns user identity and RBAC (`ROLE_USER`, `ROLE_ADMIN`); receives idempotent subscription entitlement sync events from Payment-Service; exposes internal user lookup for admin search.
- **Resume-RAG-Service (`:8082`)**: Enforces monthly resume upload quotas via reservation/consumption/release; captures Spring AI provider token metadata and emits durable AI usage records asynchronously.
- **Interview-Service (`:8083`)**: Enforces monthly interview session quotas via reservation/consumption/release; captures Spring AI provider token metadata per LLM invocation and emits durable AI usage records asynchronously.
- **React Frontend (`:5173`)**: Displays plans, Razorpay checkout, billing overview, quota usage, payment history, and an admin-only billing/usage/job management console.

---

## 2. Goals & Non-Goals

### Goals
1. Implement **Razorpay-only V1** payment processing using **Razorpay Orders** (30-day fixed-term access, manual renewal) while keeping `PaymentProviderStrategy` extensible for future providers (e.g., Stripe) and providing a `local`/`test`-only `DummyPaymentStrategy`.
2. Enforce three configurable subscription plans: **FREE** (3 resumes, 3 interviews/month), **PRO** (10 resumes, 10 interviews/month), and **PRO_PLUS** (50 configurable resumes, 50 configurable interviews/month).
3. Separate **Subscription Entitlement**, **Feature Quota Consumption**, and **Internal AI Provider Cost** into distinct domain models.
4. Enforce database-backed idempotency (`Idempotency-Key`, unique provider order/payment IDs, unique webhook event IDs, unique entitlement grant keys).
5. Capture real provider token usage (`inputTokens`, `outputTokens`, `cachedInputTokens`) across `Resume-RAG-Service` and `Interview-Service` using durable local outboxes and asynchronous batch delivery.
6. Calculate internal AI provider costs using versioned, effective-dated model pricing (`TokenCostCalculator`).
7. Support **Public Production Payment Testing** with strict test/live environment separation and clear test-mode UI indicators.
8. Provide an **Admin Panel** for manual subscription grants (`PAID`, `ADMIN_GRANTED`, `PROMOTIONAL`, `EXPIRED`), user lookup, transactions, AI cost reports, webhook logs, and job monitoring.
9. Run durable, PostgreSQL-backed, restart-safe scheduled jobs suitable for Render multi-instance/cold-start deployments.

### Non-Goals
- Implementing Stripe in V1 (interface remains extensible only).
- Automatic recurring Razorpay Subscriptions/mandates in V1 (fixed-term 30-day Orders with manual renewal).
- Direct cross-service database reads or writes.
- Storing raw card numbers, CVVs, or exposing provider secret keys to React.

---

## 3. Subscription Plans & Quota Policy

| Plan Code | Monthly Price (Default INR) | Duration | Resume Uploads / Period | Interview Sessions / Period | Premium Features |
|---|---:|---:|---:|---:|---|
| `FREE` | ₹0 (`0` minor) | 30 days (rolling) | `3` | `3` | Basic |
| `PRO` | ₹499 (`49900` minor) | 30 days | `10` | `10` | Resume + Interview Premium |
| `PRO_PLUS` | ₹999 (`99900` minor) | 30 days | `50` (configurable) | `50` (configurable) | All Pro + Highest AI Allowance |

- All prices and quota limits are stored in the `plans` table (`feature_limits` JSONB) and editable via Admin configuration without frontend code changes.
- **Quota Semantics:**
  - **Resume Upload:** Reserved before persisting/starting upload processing; finalized (`CONSUMED`) once upload is accepted/ready; released (`RELEASED`) if an internal system error prevents processing.
  - **Interview Session:** Counted as 1 session (not individual questions or follow-ups). Reserved on session creation; consumed when session starts/first answer is submitted; released if cancelled or failed internally before start.
  - **Concurrency & Idempotency:** Quota reservations use `SELECT ... FOR UPDATE` on `quota_usage` and a unique constraint on `(user_id, feature_key, idempotency_key)` in `quota_reservations`.

---

## 4. Public Production Payment Testing & Razorpay Limitations

- Deployed public testing uses **Razorpay Test Mode** (`rzp_test_*` credentials) configured separately from live credentials (`talentprep.razorpay.mode=TEST|LIVE`).
- Every order and transaction stores `payment_mode` (`LIVE`, `TEST`, `DUMMY`) determined strictly by backend configuration.
- `TEST` and `DUMMY` transactions are **excluded** from live revenue metrics and clearly badged in both Checkout UI and Admin Transaction views.
- **Documented Razorpay Public Test Limitations:**
  - In Razorpay Test Mode, only Razorpay-documented test payment instruments (test UPI IDs like `success@razorpay` / `failure@razorpay`, test netbanking, and Razorpay-approved test cards where enabled on the merchant test account) succeed. Arbitrary invented card numbers/CVVs will be rejected by Razorpay Checkout.
  - Depending on merchant KYC/account settings in Razorpay India, international or certain test card flows may be restricted in Checkout; UPI/Netbanking test methods remain the most reliable public test path and are documented in the Checkout UI and `PAYMENT_SERVICE_WEBHOOK_CONTRACT.md`.
