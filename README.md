<div align="center">

# TalentPrep

**AI-Powered Career Preparation, Resume Intelligence, Job Discovery, and Interview Simulation Platform**

[![Java](https://img.shields.io/badge/Java-17-007396?style=flat-square)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.x-6DB33F?style=flat-square)](https://spring.io/projects/spring-boot)
[![Spring AI](https://img.shields.io/badge/Spring%20AI-2.0.0-6DB33F?style=flat-square)](https://spring.io/projects/spring-ai)
[![React](https://img.shields.io/badge/React-19-61DAFB?style=flat-square&logo=react&logoColor=000)](https://react.dev/)
[![TypeScript](https://img.shields.io/badge/TypeScript-6.0-3178C6?style=flat-square&logo=typescript&logoColor=fff)](https://www.typescriptlang.org/)

TalentPrep helps candidates analyze and build ATS-ready resumes, discover relevant roles grounded in their experience, chat with a tool-using AI career agent, and practice multi-round technical and coding interviews through a unified microservices platform.

[UI Showcase](#product-ui-showcase) · [Capabilities](#core-capabilities) · [Architecture](#system-architecture) · [Tech Stack](#technology-stack) · [Services](#service-documentation) · [Getting Started](#getting-started) · [Frontend Repo](https://github.com/Kata-rahul15/TalentPrep-Frontend)

</div>

---

## Product UI Showcase

> **Screenshot slots ready:** No live UI screenshots are currently committed in this repository. Once captured from your running frontend, place the PNGs in `assets/screenshots/` and embed them directly in the slots below (a ready-to-paste gallery table is included at the bottom of this section).

### 1. Authenticated Workspace (`/home`)
*Primary dashboard greeting the signed-in candidate with live ATS score status, active resume overview, and direct entry cards for Resume Analysis, Job Discovery, and AI Interviews.*

- **Capture target:** `assets/screenshots/01-workspace-home.png` (recommended wide 1440×900 capture)

### 2. Resume Dashboard & ATS Evaluation (`/resume`, `/resume/evaluation`)
*Displays parsed candidate sections alongside a structured ATS score breakdown (Overall, ATS, Keyword Match, Formatting, Technical Skills, Experience, Education), missing keywords, and prioritized improvement suggestions.*

- **Capture target:** `assets/screenshots/02-ats-evaluation.png`

### 3. Visual Resume Builder (`/resume/builder`)
*Section-by-section editor with live preview, drag/order and visibility controls, undo/redo history, 6 templates (`Classic`, `Contemporary`, `Executive`, `Minimal`, `Modern`, `Technical`), version restoration, and client-side PDF export.*

- **Capture target:** `assets/screenshots/03-resume-builder.png`

### 4. Personalized Job Discovery & Job Matching (`/jobs`, `/resume/job-match`)
*Combines **AI Find Jobs for Me** (powered by resume-derived target roles) with manual Google Jobs search, skill-overlap matching, and detailed job-description gap reports.*

- **Capture target:** `assets/screenshots/04-job-discovery.png`

### 5. AI Career Agent (`/agent`)
*Interactive career assistant grounded in the candidate's structured resume profile, `pgvector` semantic evidence, and live job search tools, displaying transparent tool-invocation traces.*

- **Capture target:** `assets/screenshots/05-ai-career-agent.png`

### 6. AI Interview Studio & Coding Workspace (`/interview`, `/interview/:sessionId`)
*Curated practice tracks (`Technical`, `System Design`, `Coding`, `HR`), pre-interview camera/mic setup, real-time STOMP interview room with speech synthesis/recognition, expandable System Design whiteboard, and embedded Monaco Editor coding rounds with sandboxed test execution.*

- **Capture target:** `assets/screenshots/06-interview-room.png` and `assets/screenshots/07-coding-workspace.png`

<details>
<summary>Recommended Screenshot Checklist & Target Paths</summary>

| Order | Screen | Route | Recommended File Path |
|---|---|---|---|
| 1 | Authenticated Dashboard | `/home` | `assets/screenshots/01-workspace-home.png` |
| 2 | ATS Score & Breakdown | `/resume/evaluation` | `assets/screenshots/02-ats-evaluation.png` |
| 3 | Resume Builder & Preview | `/resume/builder` | `assets/screenshots/03-resume-builder.png` |
| 4 | Job Search & AI Recommendations | `/jobs` | `assets/screenshots/04-job-discovery.png` |
| 5 | AI Career Agent Chat | `/agent` | `assets/screenshots/05-ai-career-agent.png` |
| 6 | Interview Studio Room | `/interview/:sessionId` | `assets/screenshots/06-interview-room.png` |
| 7 | Live Coding Workspace (Monaco) | `/interview/:sessionId` or `/interview-preview` | `assets/screenshots/07-coding-workspace.png` |

</details>

---

## Core Capabilities

### Resume Intelligence & Builder
- **Async Parsing & Single-Shot Analysis:** Accepts PDF, DOC, and DOCX uploads (up to 10 MB), extracts text with Apache Tika, and runs a structured LLM pass (`openai/gpt-oss-120b` via Groq) to extract contact details, experience, projects, skills, certifications, general ATS scores, and up to two target roles.
- **Fast DB-Backed Reads:** Subsequent dashboard, details, and ATS evaluation views query PostgreSQL directly without triggering redundant LLM calls.
- **Resume Builder & Versioning:** Interactive editor with 6 templates, `localStorage` draft recovery, server-side version snapshots (`POST /api/resumes/{id}/versions`), and PDF export (`jsPDF` + `html2canvas`).

### Job Discovery & Matching
- **AI Find Jobs for Me:** Queries SerpApi Google Jobs using the active resume's persisted target roles, caches responses in Redis (30-minute default TTL), and merges/deduplicates listings.
- **Manual Search & Job Details:** Role, location, and recency search with Redis cache-aside lookup and single-job detail retrieval.
- **Resume-to-JD Matching:** Async matching pipeline comparing saved job descriptions against vector-indexed resume evidence with weighted scoring (60% required skills, 20% preferred skills, 20% responsibilities).

### AI Career Agent & RAG
- **Vector-Grounded Q&A:** Chunks resume text, embeds with Google Gemini (`gemini-embedding-001`, 768 dimensions), indexes into PostgreSQL `pgvector`, and answers questions grounded in retrieved evidence.
- **Tool-Using Career Agent:** Uses Groq (`qwen/qwen3.8-27b`) with 5 server-side tools (`getResumeProfile`, `searchResumeEvidence`, `searchJobs`, `findJobsForMe`, `getJobDetails`), bounded 12-turn PostgreSQL memory, and read-only edit suggestions.

### AI Interview Studio (V1)
- **Multi-Round Sessions:** Supports `TECHNICAL`, `CODING`, `PROJECT`, `SYSTEM_DESIGN`, and `BEHAVIORAL` rounds across `EASY`, `MEDIUM`, `HARD`, and `MIXED` difficulties with server-enforced session timers.
- **Real-Time Hybrid REST + STOMP Pipeline:** Streams interview commands and events over `/ws/interviews` while parallel background workers handle answer evaluation, follow-up decisions, and next-question preparation.
- **Live Coding Execution:** Embedded Monaco Editor supporting Java (`openjdk-25`), Python (`python-3.14`), C++ (`g++-15`), JavaScript (`nodejs-24`), TypeScript (`typescript-deno`), and C (`gcc-15`), deterministically judged against visible and hidden test cases via OnlineCompiler.io.
- **Browser Voice & Post-Interview Review:** Client-side Web Speech API speech recognition and browser TTS (with text editing fallback), plus full transcripts, detailed reviews, and performance reports. *(Note: voice capture relies on browser Web Speech API rather than server-side Whisper transcription.)*

### Security & Service Readiness
- **Zero-Trust Perimeter:** Dual `HttpOnly` cookie session flow (15-minute `AccessToken`, 7-day rotating `RefreshToken`), double-submit CSRF protection (`X-XSRF-TOKEN`), and fail-closed Redis JWT blacklisting (`503` if Redis is unavailable).
- **OAuth2 & OTP Verification:** Email OTP registration and password reset via Brevo HTTP API, plus Google and GitHub OAuth2 login.
- **Service Wake-Up Screen:** Gateway-coordinated readiness polling (`POST /api/system/wakeup`, `GET /api/system/wakeup/status`) across all backend services before guest login.

---

## System Architecture

```mermaid
flowchart TB
    Client["React 19 + Vite SPA (:5173)"]
    Gateway["API Gateway (:8080)<br/>Spring Cloud Gateway WebFlux<br/>JWT Filter · CSRF · CORS · Wake-up"]

    Auth["Authentication-Service (:8081)<br/>Spring Boot 4.0.3 · Security · OAuth2"]
    Resume["Resume-RAG-Service (:8082)<br/>Spring Boot 4.1.0 · Spring AI · Tika"]
    Interview["Interview-Service (:8083)<br/>Spring Boot 4.1.0 · Spring AI · STOMP"]

    AuthDB[("Auth DB<br/>PostgreSQL / MySQL")]
    ResumeDB[("Resume DB<br/>PostgreSQL + pgvector")]
    InterviewDB[("Interview DB<br/>PostgreSQL")]
    Redis[("Redis (:6379)<br/>Blacklist · OTP · Job Cache")]

    Brevo["Brevo Email API &<br/>Google / GitHub OAuth2"]
    Groq["Groq Cloud LLM<br/>(gpt-oss-120b / qwen3.8-27b)"]
    Gemini["Google Gemini<br/>(gemini-embedding-001)"]
    SerpApi["SerpApi Google Jobs &<br/>Supabase / Local Storage"]
    Compiler["OnlineCompiler.io<br/>Code Sandbox"]

    Client -->|"HTTPS REST (Cookies + CSRF)"| Gateway
    Client -->|"WSS / WS (STOMP /ws/interviews)"| Gateway

    Gateway -->|"/api/auth/**"| Auth
    Gateway -->|"/api/resumes/**, /api/job-descriptions/**"| Resume
    Gateway -->|"/api/interviews/**, /ws/interviews/**"| Interview

    Interview -->|"OpenFeign (X-Internal-Service-Token)"| Resume

    Auth --> AuthDB
    Auth --> Redis
    Auth --> Brevo

    Gateway -.->|"Revocation Check"| Redis

    Resume --> ResumeDB
    Resume --> Redis
    Resume --> Groq
    Resume --> Gemini
    Resume --> SerpApi

    Interview --> InterviewDB
    Interview --> Groq
    Interview --> Compiler
```

### Component Roles

| Component | Role |
|---|---|
| **Frontend (`TalentForgeAI`)** | React 19 SPA serving the workspace UI, resume builder, job explorer, AI agent chat, and STOMP/Monaco interview room via the API Gateway. |
| **API Gateway (`:8080`)** | Single public ingress validating `AccessToken` cookies against Redis, enforcing double-submit CSRF, injecting `X-Authenticated-User-Id` headers, and monitoring service readiness. |
| **Authentication-Service (`:8081`)** | Manages local registration, OTP verification, password recovery, Google/GitHub OAuth2, JWT issuance, rotating refresh tokens, and Redis access-token revocation. |
| **Resume-RAG-Service (`:8082`)** | Handles resume ingestion (Apache Tika + Groq), `pgvector` embeddings (Gemini), RAG/Career Agent tools, ATS analysis, job matching, builder/versions, and cached SerpApi job search. |
| **Interview-Service (`:8083`)** | Orchestrates multi-round AI interviews over REST and STOMP WebSockets, runs async evaluation/follow-up workers, integrates with `Resume-RAG-Service` via OpenFeign, and grades code via OnlineCompiler.io. |

---

## Technology Stack

| Layer | Technologies |
|---|---|
| **Frontend** | React 19, TypeScript 6, Vite 8, Tailwind CSS v4, React Router v7, TanStack Query v5, Axios, `@stomp/stompjs`, `@monaco-editor/react`, React Hook Form, Zod, `jspdf`, `html2canvas` |
| **Backend & Gateway** | Java 17, Spring Boot 4.0.3 / 4.1.x, Spring Cloud Gateway (WebFlux), Spring Cloud OpenFeign (`2025.1.3`), Spring WebSocket (STOMP), Spring Security, Spring Data JPA |
| **AI & Document Processing** | Spring AI `2.0.0`, Groq Cloud (`openai/gpt-oss-120b`, `qwen/qwen3.8-27b`), Google Gemini Embeddings (`gemini-embedding-001`), Apache Tika `2.9.2` |
| **Data, Cache & Storage** | PostgreSQL (`pgvector` extension for vector search; MySQL driver also present in Auth), Redis, Supabase Storage (`prod` profile) / local filesystem (`local` profile) |
| **External Integrations** | SerpApi (`google_jobs`), OnlineCompiler.io, Brevo HTTP v3 Email API, Google & GitHub OAuth2 |
| **Build & Packaging** | Maven Wrapper (`./mvnw`), npm, multi-stage `Dockerfile` per backend service, `vercel.json` for frontend SPA routing |

---

## Monorepo Structure

```text
TalentPrep-microservices/
├── api-gateway/              # Spring Cloud Gateway WebFlux (:8080)
├── Authentication-Service/   # Identity, JWT, OAuth2, OTP, RBAC (:8081)
├── Resume-RAG-Service/       # Resume AI, pgvector RAG, Career Agent, Jobs (:8082)
├── interview-service/        # Multi-round AI & Coding Interviews (:8083)
├── frontend/                 # React 19 + Vite SPA (:5173, synced with TalentPrep-Frontend)
├── docs/                     # Internal architecture & walkthrough docs (gitignored)
├── .gitignore
└── README.md
```

Keeping the four Java microservices alongside the synced `frontend/` workspace allows end-to-end changes across REST contracts, STOMP WebSocket events, Gateway security headers, and UI flows to be developed and verified together while preserving independent Maven builds and Dockerfiles per service.

---

## Service Documentation

Detailed endpoint references, environment variables, database notes, and build/Docker instructions live in each project's README:

| Project | Responsibility | Documentation |
|---|---|---|
| **API Gateway** | Routing, JWT/Redis revocation check, CSRF, CORS, and service wake-up | [api-gateway/README.md](api-gateway/README.md) |
| **Authentication Service** | Registration, OTPs, OAuth2 (Google/GitHub), JWTs, refresh rotation, RBAC | [Authentication-Service/README.md](Authentication-Service/README.md) |
| **Resume-RAG Service** | Resume parsing, LLM analysis, `pgvector` RAG, Career Agent, job search, builder | [Resume-RAG-Service/README.md](Resume-RAG-Service/README.md) |
| **Interview Service** | Adaptive multi-round interviews, STOMP events, async workers, OnlineCompiler judging | [interview-service/README.md](interview-service/README.md) |
| **Frontend (`TalentForgeAI`)** | React 19 SPA, auth/CSRF client, resume builder, jobs, agent, interview studio | [frontend/README.md](frontend/README.md) |

---

## Getting Started

### High-Level Prerequisites

- **Runtimes & Build Tools:** Java 17+, Node.js (Vite 8 compatible), npm
- **Datastores:** PostgreSQL (with `pgvector` enabled for `Resume-RAG-Service`), Redis
- **External APIs (per service needs):** Groq API key, Google Gemini API key, Brevo API key, SerpApi key, OnlineCompiler.io API key, and optional Google/GitHub OAuth2 client credentials

### Startup Order

1. **Configure environment variables** for each service using its respective README (`jwt_secret_key` must match between `Authentication-Service` and `api-gateway`; `INTERVIEW_TO_RESUME_INTERNAL_TOKEN` must match between `Resume-RAG-Service` and `interview-service`). Never commit `.env` files or real secrets.
2. **Start backend services:**
   - `Authentication-Service` (`:8081`) — see [Authentication-Service/README.md](Authentication-Service/README.md)
   - `Resume-RAG-Service` (`:8082`) — see [Resume-RAG-Service/README.md](Resume-RAG-Service/README.md)
   - `interview-service` (`:8083`) — see [interview-service/README.md](interview-service/README.md)
   - `api-gateway` (`:8080`) — see [api-gateway/README.md](api-gateway/README.md)
3. **Start the frontend (`:5173`):**
   - Set `VITE_API_BASE_URL=http://localhost:8080` and follow [frontend/README.md](frontend/README.md).

---

## Roadmap

- **Schema Migrations:** Re-enable Flyway in `interview-service` (`pom.xml` currently comments out Flyway dependencies while `V1`–`V6` SQL scripts are present in `src/main/resources/db/migration/`).
- **Local Container Code Execution:** Add an isolated container-based code runner option alongside the external OnlineCompiler.io integration.
- **Server-Side Audio STT:** Complement client-side Web Speech API voice capture with a backend speech-to-text endpoint.
- **Unified Orchestration & CI/CD:** Add root `docker-compose` orchestration and automated CI test/build workflows across all 5 projects.
