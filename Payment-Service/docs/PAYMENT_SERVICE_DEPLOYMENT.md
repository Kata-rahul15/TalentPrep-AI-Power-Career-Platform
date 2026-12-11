# TalentPrep Payment Service — Deployment Guide (Render & Vercel)

## 1. Environment Variables (`Payment-Service`, Port `8084`)

| Variable | Description | Example / Default |
|---|---|---|
| `PORT` | HTTP listen port | `8084` |
| `SPRING_PROFILES_ACTIVE` | Active Spring profile (`prod`, `local`, `test`) | `prod` |
| `DB_URL` | PostgreSQL / Supabase JDBC URL | `jdbc:postgresql://<host>:5432/talentprep_payments` |
| `DB_USERNAME` | Database username | — |
| `DB_PASSWORD` | Database password | — |
| `RAZORPAY_ENABLED` | Enable Razorpay provider | `true` |
| `RAZORPAY_MODE` | `TEST` (public test mode) or `LIVE` | `TEST` |
| `RAZORPAY_KEY_ID` | Razorpay public key (`rzp_test_...` or `rzp_live_...`) | — |
| `RAZORPAY_KEY_SECRET` | Razorpay secret key (never commit or expose to React) | — |
| `RAZORPAY_WEBHOOK_SECRET` | Razorpay webhook HMAC secret | — |
| `ALLOW_DUMMY_PROVIDER` | Must remain `false` in production | `false` |
| `PAYMENT_INTERNAL_SERVICE_TOKEN` | Shared token for `/internal/payments/**` | — |
| `AUTH_SERVICE_URL` | Internal Auth Service URL | `http://auth-service:8081` |
| `AUTH_INTERNAL_SERVICE_TOKEN` | Shared token for Auth internal sync/users | — |
| `JOBS_ENABLED` | Enable scheduled background jobs | `true` |

## 2. Existing Service Variables
- **API Gateway:** `PAYMENT_SERVICE_URL` (`http://localhost:8084` or Render private/service URL).
- **Auth Service:** `AUTH_INTERNAL_SERVICE_TOKEN`.
- **Resume-RAG-Service:** `PAYMENT_SERVICE_URL`, `PAYMENT_INTERNAL_SERVICE_TOKEN`, `BILLING_QUOTA_ENFORCED` (`false` by default; `true` to enforce), `USAGE_REPORTING_ENABLED` (`true`).
- **Interview-Service:** `PAYMENT_SERVICE_URL`, `PAYMENT_INTERNAL_SERVICE_TOKEN`, `BILLING_REMOTE_ENFORCED` (`false` by default; `true` to enforce), `USAGE_REPORTING_ENABLED` (`true`).
- **Vercel Frontend:** No provider secret keys; uses `VITE_API_BASE_URL` pointing to API Gateway and dynamically loads `https://checkout.razorpay.com/v1/checkout.js`.
