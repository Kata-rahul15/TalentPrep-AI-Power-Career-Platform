# TalentPrep Payment Service — API Contract

> **Service:** `Payment-Service` (`:8084`)  
> **Gateway Base URL:** `http://localhost:8080` (Production: Render Gateway URL)  
> **Authentication:** HttpOnly `AccessToken` cookie + `X-XSRF-TOKEN` header on unsafe methods; Gateway injects `X-Authenticated-User-Id`, `X-Authenticated-User-Email`, and `X-Authenticated-User-Role`.

---

## 1. Public / Client Billing APIs

### `GET /api/payments/plans` (alias `/api/billing/plans`)
Returns active plans from PostgreSQL (`FREE`, `PRO`, `PRO_PLUS`).

```json
{
  "plans": [
    {
      "id": "11111111-1111-1111-1111-111111111102",
      "planCode": "PRO",
      "name": "Pro",
      "description": "Expanded resume uploads, AI interviews, and premium career intelligence",
      "amountMinor": 49900,
      "currency": "INR",
      "billingInterval": "MONTHLY",
      "durationDays": 30,
      "featureLimits": {
        "resumeUploadsPerMonth": 10,
        "interviewSessionsPerMonth": 10,
        "aiAgentMessagesPerMonth": 200,
        "jobMatchesPerMonth": 50,
        "premiumResumeFeatures": true,
        "premiumInterviewFeatures": true
      },
      "active": true
    }
  ]
}
```

### `GET /api/payments/config` (alias `/api/billing/config`)
Returns frontend checkout configuration (public `keyId` only, never `keySecret` or `webhookSecret`).

### `GET /api/payments/billing` (aliases `/api/billing/overview`, `/api/subscriptions/current`)
Returns the authenticated user's active entitlement, subscription period, test-mode flag, and live quota balances.

### `POST /api/payments/orders`
Headers: `Idempotency-Key: <unique-key>` (required), `X-XSRF-TOKEN`.  
Request:
```json
{
  "planCode": "PRO",
  "provider": "RAZORPAY"
}
```
Response (`201 Created`):
```json
{
  "paymentOrderId": "uuid",
  "planCode": "PRO",
  "provider": "RAZORPAY",
  "providerOrderId": "order_Rzp123",
  "amountMinor": 49900,
  "currency": "INR",
  "paymentMode": "TEST",
  "testMode": true,
  "status": "PENDING",
  "checkout": {
    "keyId": "rzp_test_...",
    "providerOrderId": "order_Rzp123",
    "amountMinor": 49900,
    "currency": "INR",
    "testMode": true
  }
}
```
Errors: `400 MISSING_IDEMPOTENCY_KEY`, `409 IDEMPOTENCY_KEY_CONFLICT`, `422 PLAN_NOT_PURCHASABLE`, `502/503 PROVIDER_UNAVAILABLE`.

### `POST /api/payments/verify`
Verifies Razorpay checkout signature (`HMAC-SHA256(orderId + "|" + paymentId, keySecret)`) and fetches payment status from Razorpay before granting entitlement.

### `GET /api/payments/{paymentOrderId}`
Returns order status (enforces `user_id` ownership).

### `POST /api/payments/{paymentOrderId}/cancel`
Called when a user dismisses Razorpay Checkout. Checks provider order payment status first; upgrades to `SUCCEEDED` if payment was already captured, preserves `PENDING`/`PROCESSING` if outcome is uncertain, and transitions order + transaction to `CANCELLED` only when no successful payment exists.

### `POST /api/payments/{paymentOrderId}/reconcile`
Reconciles an uncertain `PENDING` or `PROCESSING` order against Razorpay (`GET /orders/{id}/payments` or `GET /orders?receipt=...`) and updates order, transaction, and subscription state safely.

### `GET /api/payments/history` (alias `/api/billing/history`)
Query params: `page`, `size`, `status`. Returns paginated `PaymentTransactionResponse`.

### `GET /api/payments/usage` (alias `/api/billing/usage`)
Returns user quota balances, billing cycle dates, estimated AI provider cost (`estimatedCostUsd`, `usdToInrRate` via `talentprep.payment.usd-to-inr-rate`), 5-category spending breakdown (`RESUME_ANALYSIS`, `CAREER_AGENT`, `INTERVIEW_AI`, `RESUME_EMBEDDINGS`, `OTHER_AI_OPERATIONS`), and daily usage trends for the current billing period. Historical unpriced records (`costAmount = null`) are reported in `unpricedRequests` without fabricating monetary values.

### `GET /api/payments/usage/history` (alias `/api/billing/usage/history`)
Query params: `page`, `size`, optional `feature` (`RESUME_ANALYSIS`, `CAREER_AGENT`, `INTERVIEW_AI`, `RESUME_EMBEDDINGS`, `OTHER_AI_OPERATIONS`, or raw `featureName`), `fromDate` (`YYYY-MM-DD`), `toDate` (`YYYY-MM-DD`). Returns paginated `AiUsageRecordResponse` including `inputTokens`, `outputTokens`, `cachedInputTokens`, `inputCost`, `outputCost`, `cachedInputCost`, `otherCost`, `costAmount`, `costCurrency`, `pricingVersion`, and `costStatus`.

### `POST /api/payments/subscriptions/cancel` (alias `/api/subscriptions/cancel`)
Cancels active subscription and downgrades entitlement to `FREE`, publishing an outbox event to Auth Service.

---

## 2. Admin APIs (`/api/admin/billing/**` & `/api/payments/refunds`)
Requires `X-Authenticated-User-Role: ADMIN` or `ROLE_ADMIN`.

- `GET /api/admin/billing/overview` — Live net revenue, test/dummy volumes separated, failure/job counts, total AI cost.
- `GET /api/admin/billing/users?query=` — Proxies Auth Service internal user directory and enriches with billing/quota state.
- `GET /api/admin/billing/users/{userId}` — Detailed user subscription, transactions, and quotas.
- `POST /api/admin/billing/subscriptions/grant` — Grants `FREE`/`PRO`/`PRO_PLUS` with `ADMIN_GRANTED` or `PROMOTIONAL` source and mandatory `reason`.
- `POST /api/admin/billing/subscriptions/{subscriptionId}/extend` — Extends `currentPeriodEnd`.
- `POST /api/admin/billing/subscriptions/{subscriptionId}/revoke` — Immediately revokes access and downgrades to `FREE`.
- `POST /api/payments/refunds` — Initiates Razorpay refund and revokes paid subscription on full refund.
- `GET /api/admin/billing/transactions?mode=&status=&page=&size=`
- `GET /api/admin/billing/usage/report` & `GET /api/admin/billing/usage/records`
- `GET /api/admin/billing/webhooks?status=` & `POST /api/admin/billing/webhooks/{webhookEventId}/retry` — Inspect webhook delivery/failure states and manually replay failed events.
- `GET /api/admin/billing/jobs` & `POST /api/admin/billing/jobs/{jobName}/trigger`
- `GET /api/admin/billing/plans` & `PUT /api/admin/billing/plans/{planCode}`
- `GET /api/admin/billing/audit-logs`

---

## 3. Internal Service-to-Service APIs (`/internal/payments/**`)
Never exposed through API Gateway. Requires `X-Internal-Service-Name` and constant-time `X-Internal-Service-Token`.

- `POST /internal/payments/usage` & `POST /internal/payments/usage/batch` — Idempotent ingestion by `usageId` (`202 Accepted`).
- `GET /internal/payments/entitlements/{userId}` — Effective plan, status, version, limits, and expiry.
- `POST /internal/payments/quotas/reserve` — Atomic `FOR UPDATE` reservation (`429 QUOTA_EXCEEDED` when exhausted).
- `POST /internal/payments/quotas/consume` — Finalizes reservation (`RESERVED` → `CONSUMED`).
- `POST /internal/payments/quotas/release` — Releases reservation on internal failure (`RESERVED` → `RELEASED`).

---

## 4. Standard Error Format
```json
{
  "timestamp": "2026-12-03T10:30:00Z",
  "status": 409,
  "errorCode": "IDEMPOTENCY_KEY_CONFLICT",
  "message": "The idempotency key was already used for a different order request.",
  "traceId": "trace-uuid"
}
```
