# TalentPrep Frontend Billing & Admin Flow

## 1. Routes (`AppRoutes.tsx`)
- `/billing` — Billing Overview (`BillingDashboardPage`)
- `/billing/plans` — Plans & Pricing + Razorpay Checkout (`PlansPricingPage`)
- `/billing/result` — Server-Verified Payment Result (`PaymentResultPage`)
- `/billing/usage` — Usage & Quotas Analytics Dashboard (`UsageDashboardPage`)
  - 4 Overview KPIs: Resume Analyses Used/Limit (progress bar), Interview Sessions Used/Limit (progress bar), Estimated AI Cost This Period (USD + optional INR toggle from backend `usdToInrRate`, distinguished from subscription charges), and Total AI Operations This Period.
  - Daily AI Operations & Usage Trends bar chart (Operations / Est. Cost toggle across the billing cycle) and 5-category AI Spending Breakdown (`Resume Analysis`, `Career Agent`, `Interview AI`, `Resume Embeddings`, `Other AI Operations`).
  - Filterable AI Usage History (`feature`, `fromDate`, `toDate`) with main columns (`Date and Time`, `Feature / Operation`, `AI Provider`, `Model`, `Estimated Cost`) and expandable row details (`Input Tokens`, `Output Tokens`, `Input Cost`, `Output Cost`, `Total Estimated Cost`, `Provider & Model`).
- `/billing/history` — Payment & Refund History (`PaymentHistoryPage`)
- `/admin/billing` — Role-Protected Admin Console (`AdminBillingPage`, guarded by `AdminRoute`)

## 2. Checkout Flow
1. User selects `PRO` or `PRO_PLUS` on `/billing/plans`.
2. React prevents double-clicks with a synchronous `useRef` checkout lock + reuses the logical attempt `Idempotency-Key` across timeout retries.
3. `billingApi.createOrder` calls `POST /api/payments/orders` via API Gateway (`withCredentials: true`, `X-XSRF-TOKEN`); Payment Service persists an initial `PENDING` transaction row.
4. `razorpayLoader.ts` loads `https://checkout.razorpay.com/v1/checkout.js` and opens Checkout using only the public `keyId` and `providerOrderId`.
5. If the user dismisses Checkout (`modal.ondismiss`), React calls `POST /api/payments/{paymentOrderId}/cancel`, which checks Razorpay for any captured payment before marking the order/transaction `CANCELLED`, invalidates `['billing']` caches, and lets the user view `/billing/history`.
6. On Razorpay completion, React submits `providerOrderId`, `providerPaymentId`, and `signature` to `POST /api/payments/verify`, invalidates `['billing']` caches, and navigates to `/billing/result`.
7. `/billing/history` displays color-coded status pills (`SUCCESS` green, `PENDING`/`PROCESSING` yellow, `FAILED` red, `CANCELLED` neutral grey) with fresh DB refetching and on-demand status reconciliation (`POST /api/payments/{paymentOrderId}/reconcile`) for pending payments.
