# TalentPrep Payment Service — System Architecture

> **Service:** `Payment-Service`  
> **Port:** `8084`  
> **Stack:** Java 17, Spring Boot 4.1.0, Spring Data JPA, Flyway, PostgreSQL, Spring Scheduler, Spring `RestClient`

---

## 1. High-Level Ecosystem Topology

```mermaid
flowchart TB
    Browser["React 19 + Vite Frontend (:5173)\nPlans | Checkout | Billing | Usage | Admin"]
    Gateway["API Gateway (:8080)\nSpring Cloud Gateway WebFlux\nJWT Cookie Auth + CSRF + Header Injection"]

    subgraph Services["Private Backend Microservices"]
        Auth["Authentication-Service (:8081)\nUsers, Roles, Tokens, Entitlement View"]
        Resume["Resume-RAG-Service (:8082)\nResume Upload, ATS, RAG, Career Agent"]
        Interview["Interview-Service (:8083)\nSessions, Questions, Eval, Reports"]
        Payment["Payment-Service (:8084)\nOrders, Subscriptions, Quotas, Usage, Costs, Jobs"]
    end

    subgraph Storage["Isolated PostgreSQL Databases"]
        AuthDB[("talentprep_auth")]
        ResumeDB[("talentprep_resumes")]
        InterviewDB[("talentprep_interviews")]
        PaymentDB[("talentprep_payments")]
    end

    Razorpay["Razorpay Orders & Webhooks API"]

    Browser -->|"HTTP REST (HttpOnly Cookies + X-XSRF-TOKEN)"| Gateway
    Gateway -->|"/api/auth/**"| Auth
    Gateway -->|"/api/resumes/**, /api/job-descriptions/**"| Resume
    Gateway -->|"/api/interviews/**, /ws/interviews/**"| Interview
    Gateway -->|"/api/payments/**, /api/subscriptions/**,\n/api/billing/**, /api/admin/billing/**"| Payment
    Razorpay -->|"POST /api/payments/webhooks/razorpay\n(X-Razorpay-Signature, Raw Body)"| Gateway

    Payment -->|"RestClient + HMAC"| Razorpay
    Payment -->|"Outbox HTTP Push\nX-Internal-Service-Token"| Auth
    Resume -->|"Quota Reserve/Consume + Usage Batch\nX-Internal-Service-Token"| Payment
    Interview -->|"Quota Reserve/Consume + Usage Batch\nX-Internal-Service-Token"| Payment

    Auth --> AuthDB
    Resume --> ResumeDB
    Interview --> InterviewDB
    Payment --> PaymentDB
```

---

## 2. Internal Layered & SOLID Package Architecture

```text
com.talentprep.payment/
├── config/                 # Properties, RestClient, Scheduler/Async, Jackson config
├── controller/             # Thin REST controllers (Client, Webhook, Internal, Admin)
├── dto/                    # Java 17 records / Lombok DTOs (request/response/internal)
├── entity/                 # JPA entities mapped to Flyway tables
│   └── enums/              # PaymentStatus, PlanCode, SubscriptionSource, UsageUnitType, etc.
├── repository/             # Spring Data JPA repositories (pessimistic lock & SKIP LOCKED queries)
├── provider/               # Strategy + Factory + Adapter pattern for payment gateways
│   ├── PaymentProviderStrategy.java
│   ├── PaymentProviderFactory.java
│   ├── razorpay/           # RazorpayClient, RazorpayPaymentStrategy, RazorpaySignatureVerifier
│   └── dummy/              # DummyPaymentStrategy (@Profile({"local", "test"}))
├── service/                # Single-responsibility domain services
│   ├── PaymentService.java
│   ├── PaymentWebhookService.java
│   ├── SubscriptionService.java
│   ├── QuotaService.java
│   ├── PlanService.java
│   ├── UsageIngestionService.java
│   ├── UsageJobSchedulingService.java
│   ├── ReconciliationService.java
│   ├── OutboxService.java
│   └── AdminBillingService.java
├── job/                    # Restart-safe PostgreSQL-locked scheduled workers
├── client/                 # AuthServiceInternalClient, RazorpayHttpClient
├── security/               # GatewayIdentityFilter, InternalServiceAuthenticationFilter
└── exception/              # Domain exceptions & @RestControllerAdvice
```

---

## 3. Payment & Webhook State Machine

```mermaid
stateDiagram-v2
    [*] --> CREATED: Order row claimed locally (receipt assigned)
    CREATED --> PENDING: Provider order created & initial tx persisted
    CREATED --> CANCELLED: Order expired with no provider payment
    CREATED --> FAILED: Permanent provider creation error
    PENDING --> PROCESSING: Payment authorized / verification in progress
    PENDING --> CANCELLED: Checkout dismissed & no successful payment
    PENDING --> SUCCEEDED: Signature & Razorpay status captured
    PENDING --> FAILED: Payment failed / amount mismatch
    PROCESSING --> SUCCEEDED: Webhook or reconciliation captured
    PROCESSING --> FAILED: Webhook payment.failed confirmed
    CANCELLED --> SUCCEEDED: Delayed payment.captured / reconciliation rescue
    FAILED --> SUCCEEDED: Delayed capture on retry / webhook
    SUCCEEDED --> SUCCEEDED: Duplicate or late FAILED/CANCELLED ignored
```

Refund lifecycle on `payment_transactions`:
`NONE` → `REFUND_PENDING` → `REFUNDED` | `REFUND_FAILED`.

### Reliability, Idempotency & Reconciliation Guarantees
- **Checkout Idempotency & Timeout Recovery:** `POST /api/payments/orders` claims `(user_id, idempotency_key)` + deterministic `receipt` (`tp_<20chars>`) first in PostgreSQL, guards concurrent threads via per-(user, key) striped lock + `FOR UPDATE`, reconciles uncertain Razorpay timeouts via `GET /v1/orders?receipt=...` before creating orders, and creates a single initial `PENDING` transaction row.
- **Checkout Dismissal (`ondismiss`):** `POST /api/payments/{paymentOrderId}/cancel` verifies Razorpay status (`GET /v1/orders/{id}/payments`), upgrades to `SUCCEEDED` if captured, preserves `PENDING`/`PROCESSING` if uncertain/authorized, and transitions to `CANCELLED` only when no successful payment exists.
- **Webhook Deduplication & Recovery:** `POST /api/payments/webhooks/razorpay` verifies raw-body HMAC signature, claims `X-Razorpay-Event-Id` under `UNIQUE(provider, provider_event_id)` + lease-based `PROCESSING` lock before isolated business execution, schedules bounded exponential retries (`RETRY_SCHEDULED` -> `FAILED`), and recovers expired `PROCESSING` leases on startup and scheduled sweeps.
- **Business-Level Activation Guard:** `SubscriptionService.activateFromPaidOrder` locks `PaymentOrder`, asserts `SUCCEEDED`, relies on `UNIQUE(payment_order_id)` on `subscriptions` + deterministic outbox `event_id` (`sub-act-<orderId>`), so multiple events for the same payment (`payment.captured`, `order.paid`, `/verify`) never double-activate or double-credit quotas.

---

## 4. Subscription Lifecycle State Machine

```mermaid
stateDiagram-v2
    [*] --> ACTIVE: Paid checkout / Admin grant / Promotional grant
    ACTIVE --> ACTIVE: Admin extend / Manual renewal
    ACTIVE --> EXPIRED: Expiration job past expires_at
    ACTIVE --> REVOKED: Admin revoke / Full refund reversal
    ACTIVE --> CANCELLED: User-initiated cancellation
    EXPIRED --> ACTIVE: New purchase or admin grant
```

---

## 5. Security Boundaries

1. **Public Client Endpoints (`/api/payments/**`, `/api/subscriptions/**`, `/api/billing/**`)**: Require Gateway-injected `X-Authenticated-User-Id` UUID. Every read/write enforces `user_id` ownership.
2. **Admin Endpoints (`/api/admin/billing/**`, `/api/payments/refunds`)**: Require Gateway-injected `X-Authenticated-User-Role` containing `ADMIN`.
3. **Razorpay Webhook (`/api/payments/webhooks/razorpay`)**: Public ingress path exempted from cookie auth & CSRF at Gateway; authenticated via constant-time `HMAC-SHA256` against the exact raw request body bytes using `RAZORPAY_WEBHOOK_SECRET`.
4. **Internal Service Endpoints (`/internal/payments/**`)**: Never routed through API Gateway; protected by `InternalServiceAuthenticationFilter` verifying `X-Internal-Service-Name` and `X-Internal-Service-Token` with `MessageDigest.isEqual`.
