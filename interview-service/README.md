# TalentPrep Interview Service

Adaptive multi-round AI interview and coding evaluation microservice for TalentPrep, built with Java 17, Spring Boot, Spring AI, Spring WebSocket (STOMP), Spring Cloud OpenFeign, PostgreSQL, and OnlineCompiler.io.

It manages interview session lifecycles, candidate context snapshotting from `Resume-RAG-Service`, asynchronous answer evaluation and follow-up branching, real-time STOMP/WebSocket event streaming, sandboxed coding test execution, and comprehensive post-interview reporting.

## Role in TalentPrep Architecture

`interview-service` runs on port `8083` behind the [API Gateway](../api-gateway/README.md), which routes both `/api/interviews/**` (REST) and `/ws/interviews/**` (WebSocket) to it.

```mermaid
flowchart LR
    Gateway["API Gateway (:8080)"]
    Interview["Interview-Service (:8083)"]
    Resume["Resume-RAG-Service (:8082)"]
    DB[("PostgreSQL")]
    Groq["Groq Cloud LLM"]
    Compiler["OnlineCompiler.io"]

    Gateway -->|"/api/interviews/** & /ws/interviews/**"| Interview
    Interview -->|"OpenFeign + X-Internal-Service-Token"| Resume
    Interview --> DB
    Interview --> Groq
    Interview --> Compiler
```

- **Gateway Identity Trust (`GatewayIdentityFilter`):** Reads `X-Authenticated-User-Id` (or fallback `X-User-Id`) and `X-Authenticated-User-Email` injected by the API Gateway; rejects requests missing a valid UUID user identity with `401`/`400`. Keep this service private behind the gateway.
- **Internal Integration with Resume-RAG-Service:** `OpenFeignResumeServiceClient` (`ResumeServiceFeignClient`) calls `GET /api/resumes/profile`, `GET /api/resumes/{resumeId}/profile`, and `GET /api/resumes/me` (fallback) with `X-Internal-Service-Name: interview-service` and `X-Internal-Service-Token`. Setup details are cached in `CandidateContextSnapshot` for 2 minutes (`SETUP_SNAPSHOT_TTL_MINUTES`), and `CandidateContextService` degrades gracefully if `Resume-RAG-Service` is unavailable.

## Implemented Features

### 1. Multi-Round Interview Engine

- **Round Types (`RoundType`):** `TECHNICAL`, `CODING`, `PROJECT`, `SYSTEM_DESIGN`, `BEHAVIORAL`.
- **Difficulty Levels (`DifficultyLevel`):** `EASY`, `MEDIUM`, `HARD`, `MIXED` (cycles `EASY` -> `MEDIUM` -> `HARD` across primary questions in `InterviewAgent`).
- **Duration Policies (`InterviewPolicyProperties`):**
  - Conversational profiles: `15` min (3 primary / 3 follow-ups / 6 max), `30` min (6 / 6 / 12), `45` min (9 / 8 / 17), `60` min (12 / 10 / 22).
  - Coding problem counts: `15` min (1), `30` min (2), `45` min (2), `60` min (2), `90` min (3).
- **Session Lifecycle (`InterviewStatus`):** `CREATED`, `IN_PROGRESS`, `PAUSED`, `ROUND_TRANSITION`, `COMPLETED`, `CANCELLED`, `FAILED`, `REPORT_GENERATED`.
- **Server-Authoritative Expiry (`SessionExpiryScheduler`):** Periodically checks active sessions (default interval `5000ms`), pauses/tracks elapsed duration, and transitions expired sessions to completion.
- **Entitlement & Quotas (`EntitlementService`):** Atomically reserves and tracks session usage in `interview_usage` (`free-tier-session-limit: 3`, `pro-tier-monthly-limit: 50`), enforced when `ENTITLEMENT_ENFORCED=true` (defaults to `false`).
- **Idempotency:** Supports `Idempotency-Key` on session creation and `clientRequestId` deduplication on answer submissions.

### 2. Asynchronous Dual-Worker Pipeline & Recovery

Submitting an answer (`POST /api/interviews/{id}/answers` or STOMP `SUBMIT_ANSWER`) persists the `InterviewAnswer`, creates durable `AsyncInterviewTask` records, and immediately returns `202 Accepted`:

1. **`AnswerEvaluationWorker`:** Evaluates technical accuracy, completeness, clarity, problem solving, strengths, improvements, and suggested ideal answer via Groq (`qwen/qwen3.8-27b` by default) and emits `ANSWER_EVALUATED`.
2. **`FollowUpDecisionWorker` & `FollowUpGenerationService`:** Decides `FOLLOW_UP` vs `MOVE_ON` (respecting `max-follow-up-depth: 1`, `max-follow-ups-per-primary: 1`, and remaining time thresholds).
3. **`QuestionPreparationWorker`:** Pre-generates the next primary question in status `READY`.
4. **`QuestionFlowCoordinator`:** Enforces canonical pessimistic lock order (`InterviewSession` -> `InterviewRound` -> `InterviewQuestion` -> `AsyncInterviewTask`), coordinates round transitions, triggers `ReportGenerationService` when all rounds/tasks complete, and publishes WebSocket events post-commit.
5. **`AsyncTaskRecoveryService`:** Recovers timed-out `PENDING`/`RUNNING` async tasks up to 3 attempts.

### 3. Hybrid REST + STOMP/WebSocket Protocol

Configured in `WebSocketConfig`, `InterviewHandshakeInterceptor`, `InterviewStompAuthorizationInterceptor`, and `JwtExpiryWebSocketHandlerDecoratorFactory`:

- **STOMP Endpoint:** `/ws/interviews` (broker heartbeats `10000ms` / `10000ms`).
- **Handshake Security:** Requires Gateway-injected user identity, valid `X-Authenticated-Token-Expires-At` header, and `XSRF-TOKEN` cookie.
- **STOMP Authorization:** Validates double-submit `X-XSRF-TOKEN` header on `CONNECT`, enforces JWT token expiration across `CONNECT`/`SEND`/`SUBSCRIBE` (and schedules disconnect on token expiry), restricts client `SEND` to `/app/interviews/**`, and restricts `SUBSCRIBE` to `/user/queue/interviews/events` and `/topic/interviews/**`.
- **Inbound Commands (`/app/interviews/{sessionId}/commands`):** `START_INTERVIEW`, `NEXT_QUESTION`, `SUBMIT_ANSWER`, `PAUSE_INTERVIEW`, `RESUME_INTERVIEW`, `SKIP_QUESTION`, `END_INTERVIEW`.
- **Outbound User Queue (`/user/queue/interviews/events`):** Emits `COMMAND_ACKNOWLEDGED`, `INTERVIEW_STARTED`, `QUESTION_GENERATED`, `FOLLOW_UP_READY`, `ANSWER_RECEIVED`, `ANSWER_EVALUATED`, `ROUND_COMPLETED`, `INTERVIEW_PAUSED`, `INTERVIEW_RESUMED`, `QUESTION_SKIPPED`, `INTERVIEW_COMPLETED`, `REPORT_READY`, and error events.

### 4. Coding Interviews and OnlineCompiler.io Integration

- **Problem Bank (`CodingProblemBankService`, `CodingProblemDataInitializer`):** Seeds and syncs coding problems in PostgreSQL with starter templates, sample test cases, and confidential hidden test cases (`coding_problems`).
- **Code Execution (`OnlineCompilerCodeExecutionService` `@Primary`, `OnlineCompilerClient`):**
  - **Run Code (`POST /api/interviews/{id}/code/run`):** Executes candidate code against visible sample test cases via OnlineCompiler (`/api/run-code-sync/` or `/api/run-tests/`).
  - **Submit Code (`POST /api/interviews/{id}/code/submit`):** `CodingSubmissionService` runs visible and server-side hidden test cases via `/api/run-tests/`. Hidden inputs and expected outputs are masked in responses (`[Hidden Test Case]`). Grading is deterministic based on compiler exit codes and test-case pass counts (no LLM scoring for coding submissions).
  - `IsolatedCodeExecutionService` remains as an offline fallback bean if `OnlineCompilerCodeExecutionService` is not selected.

#### Supported Compilers

| Language | Accepted Inputs | OnlineCompiler Identifier |
|---|---|---|
| Java | `java`, `java17`, `java21`, `java25`, `openjdk`, `openjdk-25` | `openjdk-25` |
| Python | `python`, `python3`, `python-3.14`, `py` | `python-3.14` |
| C++ | `cpp`, `c++`, `g++`, `g++-15` | `g++-15` |
| JavaScript | `javascript`, `js`, `node`, `nodejs`, `nodejs-24` | `nodejs-24` |
| TypeScript | `typescript`, `ts`, `typescript-deno` | `typescript-deno` |
| C | `c`, `gcc`, `gcc-15` | `gcc-15` |

### 5. Reports, Transcripts, and History

- Generates overall score, technical/communication/problem-solving subscores, per-round breakdowns, strengths, weaknesses, and recommendations (`ReportGenerationService`).
- Exposes session history (`GET /api/interviews/history`), full transcripts (`GET /api/interviews/{id}/transcript`), final reports (`GET /api/interviews/{id}/report`), and full session review (`GET /api/interviews/{id}/detail`).

## REST API Reference

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/health` | Service health check (`status: UP`, `service: interview-service`, `port: 8083`) |
| `GET` | `/api/interviews/setup` | Load setup prefill (`resumeId` optional) and user quota details |
| `POST` | `/api/interviews` | Create interview session and reserve quota |
| `GET` | `/api/interviews/{id}` | Get session metadata, status, and rounds |
| `POST` | `/api/interviews/{id}/start` | Start session and generate Question 1 |
| `GET` | `/api/interviews/{id}/next-question` | Get active `PENDING` question or advance to next (`204` if none) |
| `GET` | `/api/interviews/{id}/current-state` | Authoritative session + active question state for reconnect reconciliation |
| `POST` | `/api/interviews/{id}/answers` | Submit conversational answer asynchronously (`202 Accepted`) |
| `POST` | `/api/interviews/{id}/respond` | Synchronous text response turn with `InterviewAgent` |
| `POST` | `/api/interviews/{id}/code/run` | Run code against visible sample test cases via OnlineCompiler |
| `POST` | `/api/interviews/{id}/code/submit` | Judge code against visible + hidden test cases and record evaluation |
| `POST` | `/api/interviews/{id}/pause` | Pause active session |
| `POST` | `/api/interviews/{id}/resume` | Resume paused session |
| `POST` | `/api/interviews/{id}/skip` | Skip question (`?questionId=...`) |
| `POST` | `/api/interviews/{id}/end` | End session early and generate final report |
| `GET` | `/api/interviews/{id}/transcript` | Get full Q&A transcript |
| `GET` | `/api/interviews/{id}/report` | Get final performance report |
| `GET` | `/api/interviews/history` | List user's past and active interview sessions |
| `GET` | `/api/interviews/{id}/detail` | Get detailed interview review including answers, code, and report |

## Technology Stack

- **Language & Runtime:** Java 17
- **Framework:** Spring Boot `4.1.0`, Spring Cloud `2025.1.3` (OpenFeign), Spring WebSocket (STOMP)
- **AI Integration:** Spring AI `2.0.0` (`spring-ai-starter-model-openai` configured against Groq `qwen/qwen3.8-27b`)
- **Database:** PostgreSQL with Spring Data JPA / Hibernate (`ddl-auto: update`; SQL migration files `V1__`–`V6__` are present in `src/main/resources/db/migration/`, with Flyway dependencies currently commented out in `pom.xml`)
- **External Code Execution:** OnlineCompiler.io (`WebClient`)
- **Utilities:** Lombok, Jackson
- **Build:** Maven Wrapper (`./mvnw`)

## Configuration

| Variable | Description | Default |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | Active Spring profile | `local` |
| `DB_URL` | PostgreSQL JDBC URL | `jdbc:postgresql://localhost:5432/talentprep_interviews` |
| `DB_USERNAME` | PostgreSQL username | `postgres` |
| `DB_PASSWORD` | PostgreSQL password | `postgres` |
| `GROQ_API_KEY` | Groq API key for AI question/evaluation generation | Empty |
| `GROQ_BASE_URL` | OpenAI-compatible LLM base URL | `https://api.groq.com/openai/v1` |
| `INTERVIEW_AI_MODEL` | LLM model identifier | `qwen/qwen3.8-27b` |
| `INTERVIEW_AI_TEMPERATURE` | LLM sampling temperature | `0.3` |
| `INTERVIEW_AI_MAX_TOKENS` | LLM max output tokens | `4096` |
| `RESUME_SERVICE_URL` | `Resume-RAG-Service` base URL | `http://localhost:8082` |
| `INTERVIEW_TO_RESUME_INTERNAL_TOKEN` | Shared internal secret for `Resume-RAG-Service` | Empty |
| `CODE_EXECUTION_PROVIDER` | Code execution provider identifier | `onlinecompiler` |
| `CODE_EXECUTION_BASE_URL` | OnlineCompiler API base URL | `https://api.onlinecompiler.io` |
| `CODE_EXECUTION_API_KEY` | OnlineCompiler.io API key (keep secret on backend) | Empty |
| `ENTITLEMENT_ENFORCED` | Enforce session quota limits | `false` |
| `INTERVIEW_WEBSOCKET_ALLOWED_ORIGINS` | Comma-separated STOMP allowed origins | `http://localhost:5173` |

## Local Development and Build

### Prerequisites

- Java 17
- PostgreSQL database
- `Resume-RAG-Service` running (optional for manual setup fallback, required for resume-backed context)
- `GROQ_API_KEY` and `CODE_EXECUTION_API_KEY`

### Run Tests and Build

```bash
./mvnw test
./mvnw clean package
```

Run the live OnlineCompiler integration test with a valid API key:

```bash
CODE_EXECUTION_API_KEY="your-real-key" ./mvnw test -Dtest="OnlineCompilerLiveIntegrationTest"
```

### Run Locally

```bash
./mvnw spring-boot:run
```

The service listens on port `8083` by default.

### Docker Deployment

`Dockerfile` builds the executable JAR with `eclipse-temurin:17-jdk` and runs it on `eclipse-temurin:17-jre` (`EXPOSE 8083`, `--server.port=${PORT:-8083}`).

```bash
docker build -t talentprep-interview-service .
docker run -p 8083:8083 --env-file .env talentprep-interview-service
```

## Related Repositories

- Backend Monorepo: [Kata-rahul15/TalentPrep-Microservices](https://github.com/Kata-rahul15/TalentPrep-Microservices)
- Frontend Client: [Kata-rahul15/TalentPrep-Frontend](https://github.com/Kata-rahul15/TalentPrep-Frontend)
- Sibling Services: [API Gateway](../api-gateway/README.md), [Authentication-Service](../Authentication-Service/README.md), [Resume-RAG-Service](../Resume-RAG-Service/README.md), [frontend](../frontend/README.md)
