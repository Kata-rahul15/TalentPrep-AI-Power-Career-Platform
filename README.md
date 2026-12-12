# TalentPrep

**AI-Powered Career Preparation, Resume Intelligence, Job Discovery, Interview Simulation, and Subscription Management Platform**

[![Java](https://img.shields.io/badge/Java-17-007396?style=flat-square)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.x-6DB33F?style=flat-square)](https://spring.io/projects/spring-boot)
[![Spring AI](https://img.shields.io/badge/Spring%20AI-2.0.0-6DB33F?style=flat-square)](https://spring.io/projects/spring-ai)
[![React](https://img.shields.io/badge/React-19-61DAFB?style=flat-square&logo=react&logoColor=000)](https://react.dev/)
[![TypeScript](https://img.shields.io/badge/TypeScript-6.0-3178C6?style=flat-square&logo=typescript&logoColor=fff)](https://www.typescriptlang.org/)

TalentPrep is a full-stack microservices platform that brings together **AI-powered resume intelligence, visual resume building, personalized job discovery, RAG career guidance, adaptive technical interview simulation, Razorpay subscription billing, AI cost accounting, and role-based platform administration**.

Candidates can analyze and refine their resumes, discover opportunities aligned with their profile, chat with a tool-calling AI Career Agent, practice voice and coding interviews in real time, and manage 30-day subscription plans and AI usage transparency from one unified application. Administrators operate a dedicated control plane for user RBAC management, billing and refund oversight, AI spend analytics, microservice health monitoring, and plan quota configuration.

The system pairs a React 19 frontend with five independently deployable Spring Boot microservices behind a reactive API Gateway, using isolated PostgreSQL databases, Redis caching and revocation, asynchronous AI/billing pipelines, and external AI, code-execution, email, job-search, and payment integrations.

[Product Showcase](#product-showcase) · [Core Features](#core-features) · [Subscription Plans](#subscription-plans) · [Architecture](#system-architecture) · [Technology Stack](#technology-stack) · [Monorepo Structure](#monorepo-structure) · [Getting Started](#getting-started) · [Deployment](#deployment)

---

## Product Showcase

### 1. Main Dashboard

Centralized candidate workspace displaying active resume status, ATS score, interview readiness, and quick entry points across all preparation modules.

![TalentPrep Main Dashboard](assets/screenshots/dashboard.png)

### 2. Resume Analysis & Visual Resume Builder

Structured ATS evaluation with strengths, diagnostic recommendations, recommended target roles, and an interactive section-based resume editor with live preview and PDF export.

![Resume Analysis Workspace](assets/screenshots/resume-analysis.png)

![Visual Resume Builder](assets/screenshots/resume-builder.png)

### 3. Job Discovery & AI Career Agent

Personalized Google Jobs discovery with resume compatibility breakdown alongside a tool-calling AI Career Agent grounded in semantic resume retrieval.

![Job Discovery](assets/screenshots/job-discovery.png)

![AI Career Agent](assets/screenshots/career-agent.png)

### 4. AI Interview Studio

Multi-round interview simulator featuring Technical, System Design, Coding, and HR tracks, browser-based voice interaction, Monaco coding rounds, and interview history.

![AI Interview Studio](assets/screenshots/interview-studio.png)

### 5. Subscription Plans, Razorpay Checkout & AI Usage Tracking

30-day fixed-term subscription tiers (`Free`, `Pro`, `Pro Plus`), Razorpay checkout modal (supporting Test Mode verification), monthly quota meters, and itemized AI token/cost history.

![Subscription Plans and Pricing](assets/screenshots/billing-plans.png)

![Razorpay Checkout Modal](assets/screenshots/razorpay-testmode.png)

![User AI Usage and Quotas](assets/screenshots/user-ai-usage.png)

### 6. Admin Dashboard, Platform Analytics & Plan Settings

Dedicated `ROLE_ADMIN` control console for live operational telemetry, revenue and AI spend analytics, conversion tracking, platform toggles, and per-plan monthly quota configuration.

![Admin Platform Overview](assets/screenshots/Admin-Platform-overview.png)

![Admin Platform Analytics](assets/screenshots/Admin-Platform-Analysis.png)

![Admin Settings and Plan Quotas](assets/screenshots/Admin-plan-Settings.png)

---

## Core Features

### 1. Secure Authentication, Authorization & Admin User Control

The API Gateway and Authentication-Service enforce perimeter security, session lifecycle management, and role-based access control.

- **Account & Session Lifecycle:** Email registration with 6-digit Redis OTP verification, password recovery via Brevo email API, and Google/GitHub OAuth2 login.
- **Stateless JWT + Rotating Refresh Tokens:** HS256 access tokens (15-minute TTL) and persistent rotating refresh tokens (7-day TTL) transported via `HttpOnly` cookies.
- **Fail-Closed Revocation:** Redis-backed per-token blacklisting (`blacklist :{token}`) and user-level restriction keys (`user:blocked:{userId}`, `user:revoked_after:{userId}`) checked at both the gateway and Authentication-Service.
- **Gateway Perimeter & CSRF Protection:** Double-submit cookie CSRF protection (`XSRF-TOKEN` / `X-XSRF-TOKEN`), caller header sanitization, trusted identity header injection, and external blocking of internal routes (`/internal/**`, `/api/auth/internal/**`).
- **Role-Based Access Control (RBAC):** `ROLE_USER` and `ROLE_ADMIN` enforcement with `@EnableMethodSecurity` and gateway pre-evaluation of `/api/auth/admin/**`, `/api/admin/**`, and `/api/payments/refunds`.

### 2. Resume Upload, AI Analysis & Visual Resume Builder

Transform uploaded documents into structured career intelligence and exportable resumes.

- **Document Parsing & Async Pipeline:** Supports PDF, DOC, and DOCX files up to 10 MB via Apache Tika, with asynchronous AI extraction and Supabase/local file storage.
- **AI Profile & ATS Scoring:** Groq-hosted LLM processing extracts candidate details, skills, experience, projects, certifications, target roles (up to 2), and weighted ATS diagnostics.
- **Visual Resume Builder:** Section-based editor with live preview, drag/visibility ordering, 6 templates (`Classic`, `Contemporary`, `Executive`, `Minimal`, `Modern`, `Technical`), undo/redo, local draft recovery, server-side version snapshots/restoration, and client-side PDF export (`jsPDF` + `html2canvas`).

### 3. Job Discovery & Resume-to-Job Matching

Discover external listings and evaluate compatibility against saved job descriptions.

- **AI Find Jobs for Me & Manual Search:** Queries Google Jobs via SerpApi using resume-derived target roles or role/location/recency filters, with Redis cache-aside retrieval and deduplication.
- **Asynchronous Job Matching:** Evaluates saved job descriptions against semantic resume evidence stored in `pgvector` across Required Skills (60%), Preferred Skills (20%), and Responsibilities (20%).

### 4. AI Career Agent & Retrieval-Augmented Generation (RAG)

Resume-grounded conversational assistant powered by Google Gemini embeddings (`gemini-embedding-001`, 768 dimensions), PostgreSQL `pgvector`, and Spring AI tool calling.

- **Bounded Server-Side Tools:** Uses `getResumeProfile`, `searchResumeEvidence`, `searchJobs`, `findJobsForMe`, and `getJobDetails` with per-request deduplication and untrusted-input guards.
- **Persistent Conversation Memory:** Stores bounded conversation history in PostgreSQL with conversation-clear support.

### 5. AI-Powered Interview Simulation

Adaptive multi-round interviews combining REST orchestration and real-time STOMP-over-WebSocket communication (`/ws/interviews`).

- **Interview Modes & Difficulty:** Technical, Coding, Project, System Design, and Behavioral rounds across Easy, Medium, Hard, and Mixed difficulty progression.
- **Asynchronous AI Evaluation Pipeline:** Persists answers and returns `202 Accepted` while durable background workers evaluate responses, decide on follow-ups, pre-generate next questions, and recover timed-out tasks (up to 3 attempts).
- **Coding Workspace:** Embedded Monaco Editor with deterministic test-case evaluation via OnlineCompiler.io across Java (`openjdk-25`), Python (`python-3.14`), C++ (`g++-15`), JavaScript (`nodejs-24`), TypeScript (`typescript-deno`), and C (`gcc-15`), masking hidden test cases.
- **Browser Voice & Post-Interview Reports:** Web Speech API speech recognition and synthesis, complete transcripts, category scores, and performance reports.

### 6. Subscription Management & Razorpay Payment Integration

`Payment-Service` manages 30-day fixed-term plans (`FREE`, `PRO`, `PRO_PLUS`) and Razorpay billing without silent auto-renewals.

- **Idempotent Checkout & Duplicate Protection:** Order creation requires an `Idempotency-Key` header, claims `(user_id, idempotency_key)` + deterministic receipt (`tp_...`) in PostgreSQL under striped + `FOR UPDATE` locking, and reconciles uncertain Razorpay timeouts before creating new provider orders.
- **Payment Verification & Failure Handling:** Validates Razorpay checkout signatures (`HMAC-SHA256`) and verifies payment status with Razorpay before activation. Handles checkout dismissal (`/cancel`), manual order reconciliation (`/reconcile`), and full-refund subscription reversal.
- **Webhook Processing:** Verifies raw-body `X-Razorpay-Signature` HMACs, deduplicates by `X-Razorpay-Event-Id` under lease locks, and handles `payment.authorized`, `payment.captured`, `order.paid`, `payment.failed`, `refund.created`, `refund.processed`, and `refund.failed`.
- **Quota Enforcement:** Atomic `FOR UPDATE` quota reservations (`RESERVED` -> `CONSUMED` | `RELEASED`) for `RESUME_UPLOAD` and `INTERVIEW_SESSION`.

### 7. AI Token Usage, Cost Tracking & Scheduled Background Processing

End-to-end metering of LLM and embedding consumption without introducing extra microservices.

- **Service-Side Cost Calculation:** `AiCostCalculationService` (inside `Resume-RAG-Service` and `Interview-Service`) captures provider token usage via `AiUsageCaptureAdvisor`, `InterviewAiUsageCaptureAdvisor`, and `MeteredEmbeddingModel`, computes `BigDecimal` costs from versioned pricing, marks missing metadata/pricing as `UNPRICED`, and persists local outbox records.
- **Durable Batch Accounting:** `UsageJobSchedulingService` (inside `Payment-Service`) ingests batches via `POST /internal/payments/usage/batch`, schedules `usage_batches`, posts idempotent `ai_cost_ledger` entries, and syncs usage counters to `Authentication-Service`.
- **Restart-Safe Scheduled Workers:** Lease-locked PostgreSQL jobs (`OUTBOX_DELIVERY`, `USAGE_BATCH_SCHEDULING`, `USAGE_BATCH_PROCESSING`, `USAGE_RECONCILIATION`, `WEBHOOK_RETRY_RECOVERY`, `PAYMENT_RECONCILIATION`, `STALE_CLEANUP`, `SUBSCRIPTION_EXPIRATION`, `DAILY_USAGE_AGGREGATION`) plus `ApplicationReadyEvent` startup recovery.

### 8. Admin Dashboard & Administrative Controls

Dedicated `ROLE_ADMIN` console (`/admin/**`) combining Authentication-Service, Payment-Service, API Gateway, Resume-RAG-Service, and Interview-Service telemetry.

- **User & RBAC Administration:** Search/filter/sort users, inspect profile and audit trails, block/suspend/unblock/reactivate/restore accounts, revoke active sessions in Redis, promote/demote `ROLE_ADMIN` (with self-action and last-admin guards), and soft-delete users while preserving billing history.
- **Billing, Subscriptions & Analytics:** View live net revenue vs. test-mode volume, grant/extend/revoke subscriptions with mandatory audit reasons, trigger Razorpay refunds, export CSV transactions, replay failed webhooks, manually trigger scheduled jobs, inspect AI token/cost breakdowns, and monitor cross-service Resume/Interview activity.
- **Platform Controls & Health:** Toggle `registrationEnabled`, `checkoutEnabled`, `maintenanceMode`, and `aiMonthlyCostAlertUsd`; edit plan quotas and pricing; and check live microservice + Redis readiness via `GET /api/admin/services/health`.

### 9. Service Wake-Up & Readiness Monitoring

The API Gateway coordinates asynchronous cold-start health probes (`POST /api/system/wakeup`, `GET /api/system/wakeup/status`) with exponential backoff and jitter across Authentication, Resume-RAG, Interview, and Payment services (`NOT_STARTED`, `WAKING`, `READY`, `UNAVAILABLE`).

---

## Subscription Plans

Configured by `PaymentSeedInitializer` and `V2__admin_platform_settings_and_seed.sql` as 30-day fixed-term plans (`FREE` is assigned by default; `PRO` and `PRO_PLUS` are purchasable via Razorpay):

| Plan | Resume Limit (Monthly) | Interview Limit (Monthly) |
|---|---:|---:|
| **Free** (`FREE`) | 3 | 3 |
| **Pro** (`PRO`) | 10 | 10 |
| **Pro Plus** (`PRO_PLUS`) | 50 | 50 |

Additional seeded plan attributes in `Payment-Service`:

| Plan | Price (INR / 30 Days) | AI Agent Messages / Month | Job Matches / Month | Premium Resume & Interview Features |
|---|---:|---:|---:|---|
| **Free** (`FREE`) | ₹0 | 30 | 10 | Standard |
| **Pro** (`PRO`) | ₹499 | 200 | 50 | Enabled |
| **Pro Plus** (`PRO_PLUS`) | ₹999 | 1,000 | 200 | Enabled |

Administrators can inspect and update plan limits and pricing through `GET /api/admin/billing/plans` and `PUT /api/admin/billing/plans/{planCode}`.

---

## System Architecture

TalentPrep consists of six core components: the **React 19 Frontend**, **API Gateway**, **Authentication-Service**, **Resume-RAG-Service**, **Interview-Service**, and **Payment-Service**. The API Gateway is the single public HTTP/WebSocket entry point.

```mermaid
flowchart TB
    Client["React 19 Frontend (:5173)"]

    Gateway["API Gateway (:8080)<br/>Spring Cloud Gateway WebFlux<br/>Routing · JWT · CSRF · Readiness · Health"]

    Auth["Authentication-Service (:8081)<br/>JWT · OAuth2 · OTP · RBAC · Admin Users"]
    Resume["Resume-RAG-Service (:8082)<br/>Resume AI · RAG · Jobs · AiCostCalculationService"]
    Interview["Interview-Service (:8083)<br/>AI Interviews · STOMP · Coding · AiCostCalculationService"]
    Payment["Payment-Service (:8084)<br/>Razorpay · Subscriptions · Quotas · UsageJobSchedulingService"]

    AuthDB[("PostgreSQL<br/>Auth DB")]
    ResumeDB[("PostgreSQL + pgvector<br/>Resume DB")]
    InterviewDB[("PostgreSQL<br/>Interview DB")]
    PaymentDB[("PostgreSQL (payment schema)<br/>Payment DB")]
    Redis[("Redis<br/>Revocation · OTP · Job Cache")]

    Groq["Groq Cloud<br/>LLM Inference"]
    Gemini["Google Gemini<br/>Embeddings"]
    SerpApi["SerpApi<br/>Google Jobs"]
    Brevo["Brevo<br/>Email API"]
    Compiler["OnlineCompiler.io<br/>Code Execution"]
    Razorpay["Razorpay<br/>Orders & Webhooks"]
    Storage["Supabase Storage<br/>Resume Files"]

    Client -->|"HTTPS REST"| Gateway
    Client -->|"WSS / STOMP (/ws/interviews)"| Gateway
    Razorpay -->|"Webhooks (/api/payments/webhooks/razorpay)"| Gateway

    Gateway -->|"/api/auth/**"| Auth
    Gateway -->|"/api/resumes/**, /api/job-descriptions/**"| Resume
    Gateway -->|"/api/interviews/**, /ws/interviews/**"| Interview
    Gateway -->|"/api/payments/**, /api/subscriptions/**,<br/>/api/billing/**, /api/admin/billing/**"| Payment
    Gateway -.->|"Blacklist & user restriction checks"| Redis

    Auth --> AuthDB
    Auth --> Redis
    Auth --> Brevo

    Resume --> ResumeDB
    Resume --> Redis
    Resume --> Groq
    Resume --> Gemini
    Resume --> SerpApi
    Resume --> Storage
    Resume -->|"Internal Quota & Usage Batch"| Payment

    Interview --> InterviewDB
    Interview --> Groq
    Interview --> Compiler
    Interview -->|"OpenFeign (Resume Context)"| Resume
    Interview -->|"Internal Quota & Usage Batch"| Payment

    Payment --> PaymentDB
    Payment --> Razorpay
    Payment -->|"Entitlement/Usage Sync, Directory & Stats"| Auth
    Payment -.->|"Internal Admin Activity Summary"| Resume
    Payment -.->|"Internal Admin Activity Summary"| Interview
```

### Component Responsibilities

| Component | Responsibility |
|---|---|
| **React Frontend** | User and admin UI for authentication, resume tools, job discovery, AI Career Agent, live interviews, subscription checkout, usage tracking, and admin controls. |
| **API Gateway** | Centralizes routing, JWT cookie validation, fail-closed Redis revocation/block checks, CSRF protection, trusted identity header injection, WebSocket forwarding, internal route blocking, and service wake-up/health monitoring. |
| **Authentication-Service** | Handles registration, OTP verification, password recovery, OAuth2, JWT issuance, refresh-token rotation, admin RBAC/user management, and synced entitlement/usage views. |
| **Resume-RAG-Service** | Handles resume parsing, AI analysis, ATS evaluation, vector embeddings (`pgvector`), Career Agent tools, resume building, job discovery, resume-to-job matching, and internal AI cost calculation. |
| **Interview-Service** | Manages adaptive interview sessions, async AI question/evaluation workers, STOMP real-time events, coding assessments, post-interview reports, and internal AI cost calculation. |
| **Payment-Service** | Manages Razorpay orders/webhooks/refunds, 30-day subscriptions, atomic monthly quotas, AI usage batch ingestion, `ai_cost_ledger` accounting, outbox syncs to Auth, admin analytics/settings, and scheduled jobs. |

### Verified Inter-Service Communication Flows

- **Frontend <-> Backend:** All client HTTP and STOMP-over-WebSocket traffic goes exclusively through the API Gateway using `HttpOnly` cookies and `X-XSRF-TOKEN` headers.
- **Resume-RAG & Interview -> Payment-Service:** Both services enforce quotas via `/internal/payments/quotas/{reserve,consume,release}` (when enabled) and push AI cost batches to `POST /internal/payments/usage/batch`, authenticated with `X-Internal-Service-Name` and `X-Internal-Service-Token`.
- **Payment-Service -> Authentication-Service:** Outbox workers push entitlement updates (`POST /api/auth/internal/entitlements/sync`) and AI usage deltas (`POST /api/auth/internal/usage/sync`), while admin operations query `/api/auth/internal/users`, `/api/auth/internal/stats`, and `/api/auth/internal/settings/registration`.
- **Payment-Service -> Resume-RAG & Interview:** `ActivityServiceInternalClient` queries `/internal/admin/summary` and `/internal/admin/users/{userId}/summary` on both services to populate platform analytics and per-user activity summaries.
- **Interview-Service -> Resume-RAG-Service:** OpenFeign internal calls retrieve candidate resume profiles for interview setup and context snapshots.

### AI Token Usage, Cost Calculation & Billing Flow

- **`AiCostCalculationService`** runs inside **Resume-RAG-Service** and **Interview-Service** to compute `BigDecimal` token costs post-commit and queue records in local outbox tables (`resume_ai_usage_outbox`, `interview_ai_usage_outbox`).
- **`UsageJobSchedulingService`** runs inside **Payment-Service** to persist `ai_usage_records`, group them into `usage_batches`, post idempotent `ai_cost_ledger` entries under PostgreSQL lease locks, and enqueue `USAGE_SYNC` outbox events to **Authentication-Service**.

For detailed sequence and state diagrams, see [AI Usage & Cost Accounting](Payment-Service/docs/AI_USAGE_AND_COST_ACCOUNTING.md).

---

## Technology Stack

| Layer | Technologies |
|---|---|
| **Frontend** | React 19, TypeScript 6, Vite 8, Tailwind CSS v4, React Router v7, TanStack Query v5, Axios |
| **UI & Interaction** | React Hook Form, Zod, Framer Motion, GSAP, Three.js, Lucide Icons, Monaco Editor, STOMP.js, jsPDF, html2canvas |
| **Backend** | Java 17, Spring Boot 4.x, Spring WebFlux, Spring WebMVC, Spring Security, Spring Data JPA, Hibernate, Spring Scheduler, Spring RestClient |
| **Microservices & Real-Time** | Spring Cloud Gateway, Spring Cloud OpenFeign, Spring WebSocket, STOMP |
| **AI & Document Processing** | Spring AI 2.0.0, Groq Cloud, Google Gemini Embeddings (`gemini-embedding-001`), Apache Tika |
| **Databases & Migrations** | PostgreSQL, PostgreSQL `pgvector`, Flyway (Payment-Service & Auth usage/quota SQL migrations), MySQL driver support in Authentication-Service |
| **Caching & Revocation** | Redis (Spring Data Redis / Reactive Redis) |
| **Payments & Billing** | Razorpay Orders & Webhooks API (HMAC-SHA256 verification, Test/Live mode support) |
| **Storage & External APIs** | Supabase Storage, SerpApi (Google Jobs), Brevo Email API, OnlineCompiler.io, Google OAuth2, GitHub OAuth2 |
| **Build & Deployment** | Maven Wrapper, npm, Docker (multi-stage builds; AppCDS optimization in Payment-Service), Render, Vercel |

---

## Monorepo Structure

```text
TalentPrep-microservices/
│
├── api-gateway/
│   ├── docs/
│   ├── src/
│   ├── Dockerfile
│   ├── pom.xml
│   └── README.md
│
├── Authentication-Service/
│   ├── src/
│   ├── Dockerfile
│   ├── pom.xml
│   └── README.md
│
├── Resume-RAG-Service/
│   ├── docs/
│   ├── src/
│   ├── Dockerfile
│   ├── pom.xml
│   └── README.md
│
├── interview-service/
│   ├── docs/
│   ├── src/
│   ├── Dockerfile
│   ├── pom.xml
│   └── README.md
│
├── Payment-Service/
│   ├── docs/
│   ├── src/
│   ├── Dockerfile
│   ├── pom.xml
│   └── README.md
│
├── frontend/
│   ├── docs/
│   ├── public/
│   ├── src/
│   ├── package.json
│   ├── vercel.json
│   └── README.md
│
├── docs/
│   ├── DATABASE_OVERVIEW.md
│   ├── END_TO_END_FLOWS.md
│   ├── MICROSERVICES_COMMUNICATION.md
│   ├── SECURITY_OVERVIEW.md
│   └── SYSTEM_OVERVIEW.md
│
├── assets/
│   ├── architecture/
│   │   └── TalentPrep-overview.png
│   └── screenshots/
│       ├── Admin-Platform-Analysis.png
│       ├── Admin-Platform-overview.png
│       ├── Admin-plan-Settings.png
│       ├── billing-plans.png
│       ├── career-agent.png
│       ├── dashboard.png
│       ├── interview-studio.png
│       ├── job-discovery.png
│       ├── razorpay-testmode.png
│       ├── resume-analysis.png
│       ├── resume-builder.png
│       └── user-ai-usage.png
│
├── .gitignore
└── README.md
```

The monorepo contains five independently structured Java microservices (`api-gateway`, `Authentication-Service`, `Resume-RAG-Service`, `interview-service`, and `Payment-Service`) alongside the React frontend. Each backend service maintains its own Maven configuration and `Dockerfile`.

---

## Microservice Documentation

| Service | Main Responsibility | Documentation |
|---|---|---|
| API Gateway | Routing, JWT/Redis revocation, CSRF, WebSockets, and readiness monitoring | [API Gateway README](api-gateway/README.md) |
| Authentication-Service | Authentication, OAuth2, OTP, JWT, Admin RBAC/user management, and usage sync | [Authentication README](Authentication-Service/README.md) |
| Resume-RAG-Service | Resume intelligence, RAG, Career Agent, job discovery, builder, and AI cost calculation | [Resume Service README](Resume-RAG-Service/README.md) |
| Interview-Service | AI interviews, STOMP communication, async evaluation, coding, and AI cost calculation | [Interview Service README](interview-service/README.md) |
| Payment-Service | Razorpay billing, subscriptions, quotas, AI usage batch accounting, scheduled jobs, and admin billing | [Payment Service README](Payment-Service/README.md) |
| Frontend | React 19 UI, user workspace, checkout/usage views, and admin console | [Frontend README](frontend/README.md) |

---

## Getting Started

### Prerequisites

| Requirement | Purpose |
|---|---|
| Java 17+ | Backend microservices |
| Node.js and npm | Frontend development |
| PostgreSQL + `pgvector` | Service persistence and vector search |
| Redis | Caching, OTP storage, and token/user revocation |
| Groq API Key | LLM inference |
| Google Gemini API Key | Embedding generation |
| SerpApi API Key | Google Jobs search |
| Brevo API Key | Transactional email delivery |
| OnlineCompiler.io API Key | Coding interview execution |
| Razorpay Keys (`rzp_test_*` / `rzp_live_*`) | Subscription checkout and webhook verification |
| OAuth2 Credentials | Optional Google and GitHub authentication |

### 1. Clone the Repository

```bash
git clone https://github.com/Kata-rahul15/TalentPrep-Microservices.git

cd TalentPrep-microservices
```

### 2. Configure Environment Variables

Configure each service independently using its respective README. Key shared settings include:

- `JWT_SECRET_KEY` / `jwt_secret_key` must match between **Authentication-Service** and **API Gateway**.
- `INTERVIEW_TO_RESUME_INTERNAL_TOKEN` must match between **Interview-Service** and **Resume-RAG-Service**.
- `PAYMENT_INTERNAL_SERVICE_TOKEN` must match across **Payment-Service**, **Resume-RAG-Service**, and **Interview-Service**.
- `AUTH_INTERNAL_SERVICE_TOKEN` must match between **Payment-Service** and **Authentication-Service**.
- Razorpay credentials (`RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET`, `RAZORPAY_WEBHOOK_SECRET`) must only be placed in **Payment-Service** environment variables (never in frontend `VITE_*` variables).

Never commit `.env` files, API keys, or production credentials.

### 3. Start the Backend Services

Default local ports:

| Service | Port |
|---|---:|
| Authentication-Service | `8081` |
| Resume-RAG-Service | `8082` |
| Interview-Service | `8083` |
| Payment-Service | `8084` |
| API Gateway | `8080` |

Start each service using its Maven Wrapper:

```bash
./mvnw spring-boot:run
```

On Windows PowerShell, use `.\mvnw.cmd spring-boot:run`.

### 4. Start the Frontend

```bash
cd frontend
npm install
```

Configure `.env` to point to the API Gateway:

```env
VITE_API_BASE_URL=http://localhost:8080
VITE_INTERVIEW_WS_URL=ws://localhost:8080/ws/interviews
```

Start the development server:

```bash
npm run dev
```

The frontend runs at `http://localhost:5173`.

---

## Deployment

- **Backend Microservices (Docker / Render):** All five Java services (`api-gateway`, `Authentication-Service`, `Resume-RAG-Service`, `interview-service`, and `Payment-Service`) are packaged independently via multi-stage `Dockerfile`s. `Payment-Service` has been deployed using its `Dockerfile` (Eclipse Temurin 17, AppCDS archive, dynamic `--server.port=${PORT:-8084}`) and connects to PostgreSQL (Flyway schema `payment`), Razorpay, and sibling services through environment-configured URLs (`PAYMENT_SERVICE_URL` on the API Gateway, Resume-RAG, and Interview services; `AUTH_SERVICE_URL`, `RESUME_SERVICE_URL`, and `INTERVIEW_SERVICE_URL` on Payment-Service).
- **Frontend (Vercel):** Configured via `frontend/vercel.json` SPA rewrites, communicating exclusively with the deployed API Gateway over HTTPS/WSS (`VITE_API_BASE_URL`, `VITE_INTERVIEW_WS_URL`) and loading `https://checkout.razorpay.com/v1/checkout.js` dynamically at checkout time.
- **Deployment URLs:** Service URLs are injected through environment variables (`PAYMENT_SERVICE_URL`, `AUTH_SERVICE_URL`, `RESUME_SERVICE_URL`, `INTERVIEW_SERVICE_URL`, `VITE_API_BASE_URL`) rather than committed in source control; see [Payment-Service Deployment Guide](Payment-Service/docs/PAYMENT_SERVICE_DEPLOYMENT.md) for the full variable matrix.

---

## Future Improvements

- **Container Orchestration:** Introduce root-level Docker Compose configuration for single-command local multi-service startup.
- **Automated CI/CD:** Add automated build and test workflows across all microservices and the frontend.
- **Local Code Execution:** Add an isolated container-based execution option alongside OnlineCompiler.io.
- **Server-Side Speech Recognition:** Complement browser-based Web Speech API recognition with a backend transcription option.
- **Observability:** Expand centralized metrics, distributed tracing, and alerting across services.

---

## Repositories

- **Backend Monorepo:** [TalentPrep-Microservices](https://github.com/Kata-rahul15/TalentPrep-Microservices)
- **Frontend Repository:** [TalentPrep-Frontend](https://github.com/Kata-rahul15/TalentPrep-Frontend)

---

## Author

**Rahul**

B.Tech – Computer Science and Engineering

Built as a full-stack microservices project exploring Spring Boot, distributed service architecture, AI integration, retrieval-augmented generation, real-time interview systems, and payment/usage accounting.
