# TalentPrep

**AI-Powered Career Preparation, Resume Intelligence, Job Discovery, and Interview Simulation Platform**

[![Java](https://img.shields.io/badge/Java-17-007396?style=flat-square)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.x-6DB33F?style=flat-square)](https://spring.io/projects/spring-boot)
[![Spring AI](https://img.shields.io/badge/Spring%20AI-2.0.0-6DB33F?style=flat-square)](https://spring.io/projects/spring-ai)
[![React](https://img.shields.io/badge/React-19-61DAFB?style=flat-square&logo=react&logoColor=000)](https://react.dev/)
[![TypeScript](https://img.shields.io/badge/TypeScript-6.0-3178C6?style=flat-square&logo=typescript&logoColor=fff)](https://www.typescriptlang.org/)

TalentPrep is a microservices-based career preparation platform that brings together **AI-powered resume analysis, resume building, personalized job discovery, career guidance, and interactive technical interviews**.

Candidates can understand and improve their resumes, discover opportunities aligned with their experience, receive context-aware career guidance, and practice technical and coding interviews through one integrated platform.

The system combines a React frontend with four independently structured Spring Boot services, centralized API security, asynchronous processing, vector-based retrieval, and external AI and job-search integrations.

[Product Showcase](#product-showcase) · [Core Features](#core-features) · [Architecture](#system-architecture) · [Technology Stack](#technology-stack) · [Microservices](#microservices) · [Getting Started](#getting-started)

---

## Product Showcase

The following screenshots are intended to demonstrate the main user-facing capabilities. Add your actual application screenshots to `assets/screenshots/` and use the corresponding paths below.

### 1. Career Dashboard

Overview of the candidate's workspace, resume status, ATS score, and entry points to the platform's career preparation features.

![TalentPrep Dashboard](assets/screenshots/dashboard.png)

### 2. Resume Analysis & ATS Evaluation

Structured resume analysis with ATS scoring, keyword coverage, technical skills, missing keywords, and actionable improvement suggestions.

![Resume Analysis](assets/screenshots/resume-analysis.png)

### 3. Visual Resume Builder

Section-based resume editor with live preview, multiple templates, editing controls, version history, and PDF export.

![Resume Builder](assets/screenshots/resume-builder.png)

### 4. Job Discovery & Matching

Discover job opportunities using resume-derived target roles or manual search, and evaluate how well a resume aligns with a job description.

![Job Discovery](assets/screenshots/job-discovery.png)

### 5. AI Career Agent

An AI-powered career assistant that uses structured resume information, semantic resume retrieval, and job-search tools to provide contextual guidance.

![AI Career Agent](assets/screenshots/career-agent.png)

### 6. AI Interview Studio

Interactive interview sessions with multiple interview categories, real-time communication, browser-based voice interaction, and coding assessments.

![Interview Studio](assets/screenshots/interview-studio.png)

> **Screenshot note:** These image paths are placeholders until the corresponding PNG files are added to the repository. GitHub will display the images once the files exist.

---

## Core Features

### 1. Resume Intelligence & ATS Analysis

Transform uploaded resumes into structured candidate profiles.

- **Multiple Document Formats:** Upload PDF, DOC, and DOCX resumes, with a 10 MB upload limit.
- **Automated Parsing:** Apache Tika extracts document text for downstream processing.
- **AI-Powered Analysis:** Groq-hosted LLM processing extracts candidate details, education, experience, projects, skills, and certifications.
- **ATS Evaluation:** Generates an overall ATS score and supporting evaluation metrics, including keyword match, formatting, technical skills, experience, and education.
- **Improvement Recommendations:** Identifies missing keywords and areas where the resume can be strengthened.
- **Target Role Identification:** Generates up to two target roles based on the candidate's resume.
- **Efficient Data Retrieval:** Stores structured analysis in the database so subsequent dashboard and evaluation requests do not need to repeat the original analysis.

### 2. Visual Resume Builder

Create and customize resumes using structured candidate information.

- Section-based resume editing.
- Live resume preview.
- Drag-and-order and section visibility controls.
- Six templates: Classic, Contemporary, Executive, Minimal, Modern, and Technical.
- Undo and redo editing history.
- Local draft recovery.
- Server-side resume version snapshots and restoration.
- Client-side PDF generation using jsPDF and html2canvas.

### 3. Personalized Job Discovery

Discover opportunities using resume-derived career information or manual search.

- **AI Find Jobs for Me:** Uses target roles extracted from the candidate's resume to search for relevant opportunities.
- **Google Jobs Integration:** Retrieves job listings through SerpApi.
- **Manual Job Search:** Search using role, location, and recency filters.
- **Redis Caching:** Uses cache-aside retrieval to reduce repeated external job-search requests.
- **Result Processing:** Merges and deduplicates listings across target-role searches.
- **Job Details:** Supports retrieving individual job information.

### 4. Resume-to-Job Matching

Evaluate how closely a candidate's resume aligns with a job description.

- Save and manage job descriptions.
- Asynchronous resume-to-job matching.
- Semantic retrieval of relevant resume evidence using pgvector.
- Weighted evaluation across three dimensions:
  - Required skills: 60%
  - Preferred skills: 20%
  - Responsibilities: 20%
- Identify skill gaps and areas requiring improvement.

### 5. AI Career Agent & Retrieval-Augmented Generation

A tool-using AI assistant that provides career guidance grounded in the candidate's actual resume information.

- **Vector-Based Resume Retrieval:** Splits resume content into chunks and generates embeddings using Google Gemini.
- **Semantic Search:** Stores and retrieves resume embeddings through PostgreSQL with pgvector.
- **Context-Aware Responses:** Uses retrieved resume evidence to answer candidate-specific questions.
- **Tool Calling:** Uses server-side tools to retrieve structured resume information and access job-search capabilities.
- **Career Guidance:** Supports resume improvement, skill-gap identification, and role exploration.
- **Job Search Integration:** Can search jobs, find opportunities based on the resume, and retrieve job details.
- **Conversation Memory:** Maintains bounded conversation history using PostgreSQL-backed storage.
- **Read-Only Suggestions:** Provides recommendations without directly modifying the candidate's resume.

The Career Agent uses five tools:

| Tool | Responsibility |
|---|---|
| `getResumeProfile` | Retrieves the structured resume profile |
| `searchResumeEvidence` | Searches relevant resume content |
| `searchJobs` | Searches jobs using supplied criteria |
| `findJobsForMe` | Discovers jobs using resume-derived target roles |
| `getJobDetails` | Retrieves details for an individual job |

### 6. AI Interview Studio

Practice technical interviews through adaptive, real-time interview sessions.

- **Multiple Interview Categories:** Technical, Coding, Project, System Design, and Behavioral.
- **Difficulty Levels:** Easy, Medium, Hard, and Mixed.
- **Server-Controlled Sessions:** Session lifecycle, question progression, and time limits are managed by the backend.
- **Resume-Aware Context:** Interview preparation can use candidate resume information.
- **Hybrid Communication:** REST APIs manage session operations while STOMP over WebSocket handles real-time interview communication.
- **Asynchronous AI Processing:** Background workers handle answer evaluation, follow-up decisions, and next-question preparation.
- **Coding Workspace:** Monaco Editor integration for programming assessments.
- **External Code Execution:** OnlineCompiler.io executes submitted code against visible and hidden test cases.
- **Browser Voice Interaction:** Web Speech API supports speech recognition, with browser text-to-speech for spoken questions.
- **Post-Interview Review:** Provides transcripts, evaluations, and performance reports.

Supported coding execution environments:

| Language | Execution Environment |
|---|---|
| Java | `openjdk-25` |
| Python | `python-3.14` |
| C++ | `g++-15` |
| JavaScript | `nodejs-24` |
| TypeScript | `typescript-deno` |
| C | `gcc-15` |

Voice recognition is browser-based through the Web Speech API; server-side Whisper transcription is not currently part of this implementation.

### 7. Centralized Security & Authentication

The API Gateway and Authentication-Service work together to secure communication between the frontend and backend services.

- Email-based registration and OTP verification.
- Password recovery using email OTP.
- Google and GitHub OAuth2 login.
- JWT-based authentication.
- Short-lived access tokens and rotating refresh tokens.
- HttpOnly authentication cookies.
- Redis-backed access-token revocation.
- Role-based access control.
- Double-submit cookie CSRF protection at the gateway.
- CORS configuration for the frontend.
- Trusted identity header propagation to downstream services.

### 8. Service Wake-Up & Readiness Monitoring

The API Gateway coordinates backend service wake-up and readiness monitoring.

- Asynchronous health probes for Authentication, Resume, and Interview services.
- Independent readiness tracking for each service.
- Exponential retry backoff with jitter.
- Configurable connection timeouts and monitoring duration.
- Readiness states: `NOT_STARTED`, `WAKING`, `READY`, and `UNAVAILABLE`.
- Frontend-accessible wake-up and status endpoints.

This is particularly useful for deployments where backend services may take time to start after inactivity.

---

## System Architecture

TalentPrep follows a microservices architecture in which each backend service owns a distinct business responsibility. The API Gateway acts as the single public backend entry point and routes requests to the appropriate service.

```mermaid
flowchart TB
    Client["React 19 Frontend"]

    Gateway["API Gateway<br/>Spring Cloud Gateway WebFlux<br/>Routing · Security · CSRF · Readiness"]

    Auth["Authentication-Service<br/>JWT · OAuth2 · OTP · RBAC · Usage View"]
    Resume["Resume-RAG-Service<br/>Resume AI · RAG · Jobs · AiCostCalculationService"]
    Interview["Interview-Service<br/>AI Interviews · STOMP · Coding · AiCostCalculationService"]
    Payment["Payment-Service<br/>Razorpay · Subscriptions · Quotas · UsageJobSchedulingService"]

    AuthDB[("Authentication Database")]
    ResumeDB[("PostgreSQL + pgvector")]
    InterviewDB[("Interview Database")]
    PaymentDB[("Payment Database")]
    Redis[("Redis<br/>Revocation · OTP · Job Cache")]

    Groq["Groq Cloud<br/>LLM Inference"]
    Gemini["Google Gemini<br/>Embeddings"]
    SerpApi["SerpApi<br/>Google Jobs"]
    Brevo["Brevo<br/>Email API"]
    Compiler["OnlineCompiler.io<br/>Code Execution"]
    Razorpay["Razorpay<br/>Payments & Webhooks"]
    Storage["Supabase Storage<br/>Resume Files"]

    Client -->|"HTTPS REST"| Gateway
    Client -->|"WSS / STOMP"| Gateway

    Gateway --> Auth
    Gateway --> Resume
    Gateway --> Interview
    Gateway --> Payment
    Gateway -.->|"Token revocation checks"| Redis

    Auth --> AuthDB
    Auth --> Redis
    Auth --> Brevo

    Resume --> ResumeDB
    Resume --> Redis
    Resume --> Groq
    Resume --> Gemini
    Resume --> SerpApi
    Resume --> Storage
    Resume -->|"Internal Usage & Quota"| Payment

    Interview --> InterviewDB
    Interview --> Groq
    Interview --> Compiler
    Interview -->|"OpenFeign"| Resume
    Interview -->|"Internal Usage & Quota"| Payment

    Payment --> PaymentDB
    Payment --> Razorpay
    Payment -->|"Internal Entitlement & Usage Sync"| Auth
```

### Service Responsibilities

| Component | Responsibility |
|---|---|
| **React Frontend** | Provides the user interface for authentication, resume management, job discovery, AI career assistance, and interview sessions. |
| **API Gateway** | Centralizes routing, JWT validation, Redis revocation checks, CSRF protection, trusted identity propagation, WebSocket forwarding, and service readiness monitoring. |
| **Authentication-Service** | Handles registration, OTP verification, password recovery, OAuth2, JWT issuance, refresh-token rotation, and role-based access control. |
| **Resume-RAG-Service** | Handles resume parsing, AI analysis, ATS evaluation, vector-based retrieval, Career Agent tools, resume building, job discovery, and resume-to-job matching. |
| **Interview-Service** | Manages interview sessions, AI question generation, answer evaluation, asynchronous processing, real-time STOMP communication, and coding assessments. |
| **Payment-Service** | Manages Razorpay Orders/webhooks, 30-day subscription plans (`FREE`, `PRO`, `PRO_PLUS`), monthly feature quotas, AI token usage ingestion, internal cost accounting, and scheduled reconciliation jobs. |
| **Redis** | Supports access-token revocation, OTP storage, and job-search caching. |
| **PostgreSQL + pgvector** | Stores structured resume information and vector embeddings for semantic retrieval. |

### Important Communication Flows

**Frontend to Backend**

All frontend backend communication goes through the API Gateway. The frontend does not directly call individual deployed microservice URLs.

**Interview to Resume Service**

Interview-Service communicates with Resume-RAG-Service through OpenFeign for internal resume-related operations.

**Real-Time Interview Communication**

REST APIs handle interview session operations, while STOMP over WebSocket supports real-time commands and events through the gateway.

**AI and External Integrations**

Each service integrates with the external systems required for its responsibilities, keeping AI inference, embeddings, job search, email delivery, and code execution separate from the gateway.

### AI Token Usage, Cost Calculation & Billing Architecture

No new microservices were introduced:
- **`AiCostCalculationService`** is an internal business service inside **Resume-RAG-Service** and **Interview-Service**.
- **`UsageJobSchedulingService`** is an internal business service inside **Payment-Service**.
- **Authentication-Service** owns user identity, roles, and synced entitlement/usage views via authenticated internal endpoints.

For complete Mermaid diagrams covering end-to-end AI usage flow, Resume/Interview cost calculation, Payment usage persistence, batch scheduling and processing, Auth integration, and failure/retry recovery, see [AI Usage & Cost Accounting](Payment-Service/docs/AI_USAGE_AND_COST_ACCOUNTING.md).

```mermaid
flowchart LR
    Resume["Resume-RAG-Service<br/>AiUsageCaptureAdvisor + MeteredEmbeddingModel<br/>→ AiCostCalculationService → resume_ai_usage_outbox"]
    Interview["Interview-Service<br/>InterviewAiUsageCaptureAdvisor<br/>→ AiCostCalculationService → interview_ai_usage_outbox"]
    Payment["Payment-Service<br/>UsageJobSchedulingService<br/>→ usage_batches → ai_cost_ledger → outbox_events"]
    Auth["Authentication-Service<br/>/api/auth/internal/entitlements/sync<br/>/api/auth/internal/usage/sync"]

    Resume -->|"POST /internal/payments/usage/batch"| Payment
    Interview -->|"POST /internal/payments/usage/batch"| Payment
    Payment -->|"Authenticated Outbox Sync"| Auth
```

---

## Technology Stack

| Layer | Technologies |
|---|---|
| **Frontend** | React 19, TypeScript 6, Vite 8, Tailwind CSS v4, React Router v7, TanStack Query v5, Axios |
| **UI & Interaction** | React Hook Form, Zod, Monaco Editor, STOMP.js, jsPDF, html2canvas |
| **Backend** | Java 17, Spring Boot 4.x, Spring WebFlux, Spring MVC, Spring Security |
| **Microservices & Communication** | Spring Cloud Gateway, Spring Cloud OpenFeign, Spring WebSocket, STOMP |
| **AI Integration** | Spring AI 2.0.0, Groq Cloud, Google Gemini Embeddings |
| **Document Processing** | Apache Tika |
| **Databases** | PostgreSQL, MySQL driver support in Authentication-Service |
| **Vector Search** | PostgreSQL pgvector |
| **Caching & Revocation** | Redis |
| **Storage** | Supabase Storage and local filesystem profiles |
| **External Integrations** | SerpApi, Brevo, OnlineCompiler.io, Google OAuth2, GitHub OAuth2 |
| **Build & Deployment** | Maven Wrapper, npm, Docker, Vercel |

---

## Monorepo Structure

```text
TalentPrep-microservices/
│
├── api-gateway/
│   ├── src/
│   ├── Dockerfile
│   └── README.md
│
├── Authentication-Service/
│   ├── src/
│   ├── Dockerfile
│   └── README.md
│
├── Resume-RAG-Service/
│   ├── src/
│   ├── Dockerfile
│   └── README.md
│
├── interview-service/
│   ├── src/
│   ├── Dockerfile
│   └── README.md
│
├── Payment-Service/
│   ├── src/
│   ├── Dockerfile
│   └── README.md
│
├── frontend/
│   ├── src/
│   ├── public/
│   └── README.md
│
├── assets/
│   ├── architecture/
│   │   └── talentprep-architecture.svg
│   └── screenshots/
│       ├── dashboard.png
│       ├── resume-analysis.png
│       ├── resume-builder.png
│       ├── job-discovery.png
│       ├── career-agent.png
│       └── interview-studio.png
│
├── .gitignore
└── README.md
```

The monorepo brings together four independently structured Java microservices and the React frontend.

Each backend service maintains its own Maven build configuration and Dockerfile, while the frontend maintains its independent Node.js build setup. This makes it possible to develop and maintain individual services while keeping the overall platform in one repository.

---

## Microservice Documentation

Each service has its own README containing implementation details, API references, configuration, dependencies, and local development instructions.

| Service | Main Responsibility | Documentation |
|---|---|---|
| API Gateway | Routing, security, CSRF, WebSockets, and readiness monitoring | [API Gateway README](api-gateway/README.md) |
| Authentication-Service | Authentication, OAuth2, OTP, JWT, RBAC, and Admin User Management | [Authentication README](Authentication-Service/README.md) |
| Resume-RAG-Service | Resume intelligence, RAG, Career Agent, job search, and builder | [Resume Service README](Resume-RAG-Service/README.md) |
| Interview-Service | AI interviews, STOMP communication, async evaluation, and coding | [Interview Service README](interview-service/README.md) |
| Payment-Service | Razorpay billing, subscriptions, quotas, AI cost accounting, and admin analytics | [Payment Service README](Payment-Service/README.md) |
| Frontend | React application, admin dashboard, resume tools, jobs, Career Agent, and interview UI | [Frontend README](frontend/README.md) |

---

## Getting Started

### Prerequisites

| Requirement | Purpose |
|---|---|
| Java 17+ | Backend services |
| Node.js and npm | Frontend development |
| PostgreSQL | Service persistence |
| pgvector | Resume semantic retrieval |
| Redis | Caching, OTP storage, and token revocation |
| Groq API Key | LLM inference |
| Google Gemini API Key | Embedding generation |
| SerpApi API Key | Google Jobs search |
| Brevo API Key | Email delivery |
| OnlineCompiler.io API Key | Coding execution |
| OAuth2 Credentials | Optional Google and GitHub authentication |

### 1. Clone the Repository

```bash
git clone https://github.com/Kata-rahul15/TalentPrep-Microservices.git

cd TalentPrep-microservices
```

### 2. Configure Environment Variables

Configure each service independently using its respective README.

Important configuration requirements include:

- The JWT signing secret must match between Authentication-Service and API Gateway.
- The internal service authentication token must match between Interview-Service and Resume-RAG-Service.
- Database and Redis connection settings must be configured for the relevant services.
- External API credentials must be supplied through environment variables.

Never commit `.env` files, API keys, or production credentials.

### 3. Start the Backend Services

The default local service ports are:

| Service | Port |
|---|---:|
| Authentication-Service | `8081` |
| Resume-RAG-Service | `8082` |
| Interview-Service | `8083` |
| Payment-Service | `8084` |
| API Gateway | `8080` |

Start each service using its own Maven Wrapper:

```bash
./mvnw spring-boot:run
```

Run the API Gateway after configuring its downstream service URLs and Redis connection.

### 4. Start the Frontend

Navigate to the frontend directory:

```bash
cd frontend
npm install
```

Configure the frontend API base URL to point to the gateway:

```env
VITE_API_BASE_URL=http://localhost:8080
```

Start the development server:

```bash
npm run dev
```

The frontend is available at:

```text
http://localhost:5173
```

For complete service-specific setup instructions, refer to the individual README files.

---

## Deployment

The backend microservices are independently packaged using Docker, allowing each service to be built and deployed separately.

The frontend is configured for Vercel deployment, while backend services can be deployed to compatible container hosting platforms.

Deployment configuration requires the appropriate environment variables, database connections, Redis access, and external API credentials.

---

## Future Improvements

- **Container Orchestration:** Introduce root-level Docker Compose configuration for local multi-service startup.
- **Automated CI/CD:** Add automated testing and build workflows across the frontend and backend services.
- **Database Migrations:** Complete and standardize schema migration workflows across services.
- **Local Code Execution:** Add an isolated container-based execution option alongside OnlineCompiler.io.
- **Server-Side Speech Recognition:** Complement browser-based speech recognition with a backend transcription integration.
- **Observability:** Expand centralized monitoring, tracing, and service-level metrics.

---

## Repositories

- **Backend Monorepo:** [TalentPrep-Microservices](https://github.com/Kata-rahul15/TalentPrep-Microservices)
- **Frontend Repository:** [TalentPrep-Frontend](https://github.com/Kata-rahul15/TalentPrep-Frontend)

---

## Author

**Rahul**

B.Tech – Computer Science and Engineering

Built as a full-stack microservices project exploring Spring Boot, distributed service architecture, AI integration, retrieval-augmented generation, and real-time interview systems.