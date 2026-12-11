# TalentPrep Payment Service — Webhook & Public Test-Mode Contract

## 1. Razorpay Webhook Endpoint
- **URL:** `POST /api/payments/webhooks/razorpay` (routed through API Gateway as a public CSRF-exempt, cookie-exempt route preserving raw request body bytes)
- **Required Headers:**
  - `X-Razorpay-Signature`: Hex HMAC-SHA256 of the exact raw request body signed with `RAZORPAY_WEBHOOK_SECRET`.
  - `X-Razorpay-Event-Id`: Unique event ID for idempotency (falls back to SHA-256 of raw payload if omitted).

## 2. Supported Events & State Rules
| Razorpay Event | Target Payment State | Target Refund State | Notes |
|---|---|---|---|
| `payment.authorized` | `PROCESSING` | — | Awaits capture |
| `payment.captured` | `SUCCEEDED` | — | Grants 30-day subscription idempotently |
| `order.paid` | `SUCCEEDED` | — | Grants 30-day subscription idempotently |
| `payment.failed` | `FAILED` | — | Ignored if order is already `SUCCEEDED` |
| `refund.created` | — | `REFUND_PENDING` | Marks refund pending |
| `refund.processed` | — | `REFUNDED` | Revokes subscription on full refund |
| `refund.failed` | — | `REFUND_FAILED` | Preserves failure reason |

## 3. Webhook Processing States, Retries & Lease Recovery
- **States:** `RECEIVED` -> `PROCESSING` -> `PROCESSED` | `RETRY_SCHEDULED` -> `FAILED` (plus `DUPLICATE` / `IGNORED` response outcomes).
- **Atomic Claim & Lease:** Verified events are durably claimed (`PROCESSING` with `locked_by`, `processing_started_at`, `processing_lease_until`) in an isolated transaction before executing subscription/payment transitions, preventing concurrent duplicate delivery or crash loss.
- **Internal Exponential Backoff:** Transient failures transition to `RETRY_SCHEDULED` with `next_attempt_at = now + min(webhookRetryMaxSeconds, webhookRetryBaseSeconds * 2^(attempts-1))`. After `webhookMaxAttempts` (or permanent 400/422 validation errors), events move to `FAILED` for admin inspection (`GET /api/admin/billing/webhooks?status=FAILED`) and manual replay (`POST /api/admin/billing/webhooks/{id}/retry`).
- **Crash Recovery:** Both `BillingScheduledJobs.recoverOnStartup()` and `WEBHOOK_RETRY_RECOVERY` reclaim `RECEIVED`, due `RETRY_SCHEDULED`, and expired-lease `PROCESSING` records.

## 4. Public Production Testing with Razorpay Test Mode
- When `RAZORPAY_MODE=TEST` (using `rzp_test_*` keys), orders and transactions are tagged `payment_mode = TEST`.
- `TEST` transactions are excluded from live revenue reports and visibly badged in both Checkout and Admin UI.
- **Provider Limitations:** Razorpay Test Mode only accepts Razorpay-approved test instruments (e.g., test UPI `success@razorpay` / `failure@razorpay`, test netbanking, and Razorpay test cards where enabled by merchant settings). Arbitrary fake card numbers/CVVs are rejected by Razorpay Checkout.
