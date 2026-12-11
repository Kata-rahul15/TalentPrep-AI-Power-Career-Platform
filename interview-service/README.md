# TalentPrep Interview Service

**Adaptive AI Interview Engine & Coding Evaluation | Java 17 | Spring Boot | WebSocket**

The **Interview Service** is the real-time interview engine of [TalentPrep](https://github.com/Kata-rahul15/TalentPrep-Microservices), an AI-powered, microservices-based career platform.

Built using Java 17, Spring Boot, Spring AI, and WebSocket, the service provides adaptive interview sessions, AI-generated questions, asynchronous answer evaluation, follow-up question generation, coding assessments, and comprehensive interview performance reports.

It combines stateful interview orchestration, background processing, real-time event streaming, resume-based candidate context, and external code execution to simulate structured technical interview experiences.

## Key Features

### 1. Adaptive Multi-Round AI Interview Engine

Supports configurable interview sessions with different interview types, difficulty levels, and durations.

- **Multiple Interview Rounds:** Supports Technical, Coding, Project, System Design, and Behavioral interview rounds.
- **Adaptive Difficulty:** Supports Easy, Medium, Hard, and Mixed difficulty modes. Mixed difficulty progresses through difficulty levels across primary questions.
- **Duration-Based Policies:** Configures interview structure and question limits based on session duration.
- **Session Lifecycle Management:** Tracks interview sessions through states such as Created, In Progress, Paused, Round Transition, Completed, Cancelled, Failed, and Report Generated.
- **Resume-Based Context:** Retrieves candidate profile information from Resume-RAG-Service to personalize interview preparation.
- **Candidate Context Snapshots:** Stores interview setup context to reduce repeated resume-service calls and maintain consistent session context.
- **Session Expiration:** Uses server-side scheduled processing to track elapsed session time and automatically transition expired sessions.
- **Usage Entitlements:** Supports session quotas for different subscription tiers when entitlement enforcement is enabled.
- **Idempotent Operations:** Supports idempotency keys for session creation and request identifiers for answer-submission deduplication.

### 2. Asynchronous AI Answer Evaluation Pipeline

Designed to process interview answers without blocking the client while AI evaluation and question preparation take place.

When a candidate submits an answer, the service persists the answer and creates durable asynchronous tasks before returning `202 Accepted`.

The processing pipeline includes:

- **Answer Evaluation:** Evaluates technical accuracy, completeness, clarity, problem-solving ability, strengths, areas for improvement, and suggested ideal answers.
- **Follow-Up Decision:** Determines whether an answer warrants a follow-up question or whether the interview should proceed.
- **Follow-Up Generation:** Generates contextual follow-up questions based on the candidate's previous answer.
- **Next Question Preparation:** Pre-generates upcoming primary questions to reduce delays between interview turns.
- **Interview Flow Coordination:** Coordinates question state, round transitions, task completion, and session progression.
- **Task Recovery:** Detects timed-out or interrupted background tasks and retries eligible work.

The pipeline uses durable task records, coordinated state transitions, database locking, and post-commit event publication to maintain consistency between asynchronous processing and the interview session state.

### 3. Real-Time Interview Communication with STOMP/WebSocket

Implements a hybrid REST and STOMP/WebSocket communication model for interview session management and live interview interaction.

- **Real-Time Event Streaming:** Streams question updates, answer processing events, session lifecycle changes, and interview completion events.
- **STOMP Command Protocol:** Accepts interview commands through session-specific destinations.
- **User-Specific Event Queue:** Delivers interview events through authenticated user queues.
- **Session Synchronization:** Provides authoritative current-state endpoints to reconcile client state after reconnection.
- **Connection Security:** Validates gateway-provided identity, token expiration, and CSRF-related credentials during WebSocket connection and messaging.
- **JWT Expiration Handling:** Enforces token expiration during WebSocket communication and disconnects sessions when their authentication expires.
- **Destination Authorization:** Restricts client messaging to approved application destinations and subscription channels.

The real-time communication layer allows the frontend to receive interview updates without repeatedly polling for every interaction.

### 4. Coding Interviews and Automated Code Evaluation

Provides a coding interview environment with executable problem statements, starter templates, visible sample test cases, and server-side hidden test cases.

- **Coding Problem Bank:** Maintains coding problems, starter code, sample tests, and hidden tests in PostgreSQL.
- **Code Execution:** Runs candidate submissions through OnlineCompiler.io.
- **Run Code:** Executes source code against visible sample test cases for iterative development.
- **Submit Code:** Evaluates submissions against both visible and hidden test cases.
- **Hidden Test Protection:** Masks hidden test inputs and expected outputs in client-facing responses.
- **Deterministic Evaluation:** Grades coding submissions using execution results and test-case outcomes instead of LLM-generated scores.
- **Multi-Language Support:** Supports Java, Python, C++, JavaScript, TypeScript, and C.

### Supported Languages

| Language | Compiler / Runtime |
|---|---|
| Java | OpenJDK 25 |
| Python | Python 3.14 |
| C++ | GCC 15 |
| JavaScript | Node.js 24 |
| TypeScript | Deno |
| C | GCC 15 |

### 5. Interview Reports, Transcripts, and Session History

Provides a structured review of interview performance after session completion.

- **Overall Performance Score:** Generates an overall evaluation of the candidate's performance.
- **Category Scores:** Evaluates technical knowledge, communication, and problem-solving performance.
- **Round-Level Evaluation:** Provides individual round breakdowns.
- **Answer Review:** Maintains candidate answers and their corresponding evaluations.
- **Strengths and Weaknesses:** Highlights strong areas and areas that require improvement.
- **Recommendations:** Generates actionable recommendations based on interview performance.
- **Transcript Access:** Provides complete question-and-answer history.
- **Interview History:** Allows users to retrieve previous and active sessions.
- **Detailed Session Review:** Exposes session details, answers, coding submissions, and final reports.

## Role in TalentPrep Architecture

The Interview Service manages interview session orchestration, AI question generation, answer evaluation, real-time communication, coding execution, and post-interview reporting.

It runs on port `8083` behind the [API Gateway](../api-gateway/README.md), which routes both REST and WebSocket traffic to the service.

**Core integrations:**

- **API Gateway:** Routes interview REST endpoints and WebSocket traffic while providing authenticated user identity.
- **Resume-RAG-Service:** Retrieves candidate resume profiles and target-role context through internal service-to-service communication.
- **PostgreSQL:** Persists interview sessions, rounds, questions, answers, async tasks, coding problems, submissions, and reports.
- **Groq:** Powers AI question generation, answer evaluation, follow-up decisions, and interview-related AI workflows.
- **OnlineCompiler.io:** Executes candidate code against coding problem test cases.

### Identity and Internal Service Communication

- Browser requests pass through the API Gateway.
- User identity is propagated through gateway-injected headers.
- The service validates authenticated user identity before processing user-owned interview resources.
- Resume data is retrieved through authenticated internal calls to Resume-RAG-Service.
- Internal communication uses `X-Internal-Service-Name` and `X-Internal-Service-Token` headers.

### AI Usage Metering & Cost Calculation

- **`InterviewAiUsageCaptureAdvisor` & `InterviewAiUsageContext`:** Captures provider-reported token usage per distinct LLM invocation (primary question generation, next-question preparation, coding fallback generation, answer evaluation, follow-up decision, follow-up question generation) with `interviewId`, `answerId`, `questionId`, and `evaluationTaskId`.
- **`AiCostCalculationService`:** Business service inside `Interview-Service` (not a separate microservice) that resolves configurable model pricing (`talentprep.ai.pricing.*`), computes `BigDecimal` costs without double-counting cached tokens, marks missing pricing/metadata `UNPRICED`, and persists calculated usage to `interview_ai_usage_outbox`.
- **`InterviewAiUsageOutboxService`:** Schedules post-commit cost calculation and delivers calculated usage batches asynchronously to `Payment-Service` (`POST /internal/payments/usage/batch`) with exponential backoff retries.

## Interview Session Processing

### Answer Evaluation and Question Flow

1. The candidate submits an answer through REST or STOMP.
2. The answer is persisted in PostgreSQL.
3. Durable asynchronous evaluation tasks are created.
4. The request returns `202 Accepted` while background processing continues.
5. The Answer Evaluation Worker evaluates the candidate's response.
6. The Follow-Up Decision Worker determines whether to generate a follow-up or move forward.
7. If needed, a follow-up question is generated based on the candidate's answer.
8. The Question Preparation Worker prepares the next primary question.
9. The Question Flow Coordinator synchronizes question, round, and session state.
10. Events are published to the frontend after successful state transitions.
11. The interview advances through its configured rounds and duration policy.
12. Once all rounds and processing tasks are completed, report generation is triggered.

### Background Processing and Recovery

The service uses dedicated background workers and persisted task records to manage AI processing.

- Answer evaluation is handled independently from the initial submission request.
- Follow-up decisions and generation operate through background processing.
- Upcoming primary questions are prepared asynchronously.
- The Question Flow Coordinator manages database locking and canonical entity-lock ordering.
- WebSocket events are published after transaction commit.
- The Async Task Recovery Service retries eligible failed or timed-out tasks, up to three attempts.

This architecture separates client interaction from expensive AI processing while maintaining a coordinated interview state.

## REST API Reference

### Health and Session Setup

| Method | Endpoint | Description |
|---|---|---|
| GET | `/health` | Service health check |
| GET | `/api/interviews/setup` | Retrieve interview setup data, resume prefill, and quota information |
| POST | `/api/interviews` | Create an interview session and reserve usage quota |
| GET | `/api/interviews/{id}` | Retrieve interview metadata, status, and rounds |
| GET | `/api/interviews/{id}/current-state` | Retrieve authoritative session and active question state |

### Interview Lifecycle and Question Flow

| Method | Endpoint | Description |
|---|---|---|
| POST | `/api/interviews/{id}/start` | Start an interview and generate the initial question |
| GET | `/api/interviews/{id}/next-question` | Retrieve or advance to the next available question |
| POST | `/api/interviews/{id}/answers` | Submit an answer for asynchronous evaluation |
| POST | `/api/interviews/{id}/respond` | Submit a synchronous text response through the Interview Agent |
| POST | `/api/interviews/{id}/pause` | Pause an active interview |
| POST | `/api/interviews/{id}/resume` | Resume a paused interview |
| POST | `/api/interviews/{id}/skip` | Skip a question |
| POST | `/api/interviews/{id}/end` | End an interview early and trigger final report generation |

### Coding Evaluation

| Method | Endpoint | Description |
|---|---|---|
| POST | `/api/interviews/{id}/code/run` | Execute code against visible sample tests |
| POST | `/api/interviews/{id}/code/submit` | Evaluate code against visible and hidden test cases |

### Reports and History

| Method | Endpoint | Description |
|---|---|---|
| GET | `/api/interviews/{id}/transcript` | Retrieve the full interview transcript |
| GET | `/api/interviews/{id}/report` | Retrieve the final performance report |
| GET | `/api/interviews/history` | Retrieve the user's interview history |
| GET | `/api/interviews/{id}/detail` | Retrieve complete session review details |

## WebSocket/STOMP Protocol

The service uses STOMP over WebSocket for real-time interview interaction.

### Endpoint

```text
/ws/interviews
```

### Client Command Destination

```text
/app/interviews/{sessionId}/commands
```

### Supported Commands

| Command | Purpose |
|---|---|
| `START_INTERVIEW` | Start the interview |
| `NEXT_QUESTION` | Advance to the next question |
| `SUBMIT_ANSWER` | Submit an answer for evaluation |
| `PAUSE_INTERVIEW` | Pause the session |
| `RESUME_INTERVIEW` | Resume the session |
| `SKIP_QUESTION` | Skip the active question |
| `END_INTERVIEW` | End the interview |

### User Event Destination

```text
/user/queue/interviews/events
```

### Event Types

| Event | Purpose |
|---|---|
| `COMMAND_ACKNOWLEDGED` | Acknowledge command processing |
| `INTERVIEW_STARTED` | Indicate interview start |
| `QUESTION_GENERATED` | Notify that a question was generated |
| `FOLLOW_UP_READY` | Indicate follow-up availability |
| `ANSWER_RECEIVED` | Notify answer receipt |
| `ANSWER_EVALUATED` | Deliver answer evaluation |
| `ROUND_COMPLETED` | Indicate round completion |
| `INTERVIEW_PAUSED` | Notify session pause |
| `INTERVIEW_RESUMED` | Notify session resumption |
| `QUESTION_SKIPPED` | Notify skipped question |
| `INTERVIEW_COMPLETED` | Indicate interview completion |
| `REPORT_READY` | Notify report availability |
| Error Events | Deliver command or processing errors |

## Technology Stack

| Category | Technology |
|---|---|
| Language | Java 17 |
| Backend Framework | Spring Boot 4.1.0 |
| Microservice Communication | Spring Cloud OpenFeign |
| Real-Time Communication | Spring WebSocket, STOMP |
| AI Framework | Spring AI 2.0.0 |
| LLM Provider | Groq OpenAI-Compatible API |
| AI Model | `qwen/qwen3.8-27b` |
| Database | PostgreSQL |
| Persistence | Spring Data JPA, Hibernate |
| Code Execution | OnlineCompiler.io |
| HTTP Client | WebClient |
| Utilities | Lombok, Jackson |
| Build Tool | Maven Wrapper |
| Containerization | Docker, Eclipse Temurin 17 |

## Configuration

| Variable | Description | Default |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | Active Spring profile | `local` |
| `DB_URL` | PostgreSQL JDBC URL | `jdbc:postgresql://localhost:5432/talentprep_interviews` |
| `DB_USERNAME` | Database username | `postgres` |
| `DB_PASSWORD` | Database password | `postgres` |
| `GROQ_API_KEY` | Groq API key | Empty |
| `GROQ_BASE_URL` | OpenAI-compatible LLM base URL | `https://api.groq.com/openai/v1` |
| `INTERVIEW_AI_MODEL` | Interview AI model | `qwen/qwen3.8-27b` |
| `INTERVIEW_AI_TEMPERATURE` | LLM sampling temperature | `0.3` |
| `INTERVIEW_AI_MAX_TOKENS` | Maximum model output tokens | `4096` |
| `RESUME_SERVICE_URL` | Resume-RAG-Service base URL | `http://localhost:8082` |
| `INTERVIEW_TO_RESUME_INTERNAL_TOKEN` | Shared internal authentication secret | Empty |
| `CODE_EXECUTION_PROVIDER` | Code execution provider | `onlinecompiler` |
| `CODE_EXECUTION_BASE_URL` | OnlineCompiler API base URL | `https://api.onlinecompiler.io` |
| `CODE_EXECUTION_API_KEY` | OnlineCompiler API key | Empty |
| `ENTITLEMENT_ENFORCED` | Enable session quota enforcement | `false` |
| `INTERVIEW_WEBSOCKET_ALLOWED_ORIGINS` | Allowed WebSocket/STOMP origins | `http://localhost:5173` |

## Local Development

### Prerequisites

- Java 17
- PostgreSQL
- Resume-RAG-Service (optional for manual setup, required for resume-backed context)
- Groq API key
- OnlineCompiler API key

### Clone Repository

```bash
git clone https://github.com/Kata-rahul15/TalentPrep-Microservices.git

cd TalentPrep-Microservices/interview-service
```

### Run Tests

```bash
./mvnw test
```

### Build

```bash
./mvnw clean package
```

### Live OnlineCompiler Integration Test

Run the live integration test using a valid API key:

```bash
CODE_EXECUTION_API_KEY="your-real-key" ./mvnw test -Dtest="OnlineCompilerLiveIntegrationTest"
```

### Run Locally

```bash
./mvnw spring-boot:run
```

The service runs on port `8083` by default.

## Docker Deployment

The Dockerfile uses a multi-stage build with Eclipse Temurin 17, building the application with a JDK and running it with a lightweight JRE.

### Build Image

```bash
docker build -t talentprep-interview-service .
```

### Run Container

```bash
docker run -p 8083:8083 --env-file .env talentprep-interview-service
```

The deployment environment must provide the required database, AI provider, resume-service integration, and code execution configuration.

## Security and Reliability

- User identity is validated using Gateway-provided identity headers.
- The service is designed to remain private behind the API Gateway.
- Internal resume-service communication is authenticated using a dedicated shared secret.
- WebSocket connections validate authentication context, token expiry, and CSRF-related headers.
- STOMP messaging is restricted to authorized destinations.
- Coding problem hidden test inputs and expected outputs are not exposed in responses.
- Answer submissions are deduplicated where client request identifiers are supplied.
- Asynchronous tasks are persisted and eligible failed or timed-out work can be recovered.
- Interview session expiry is enforced server-side.
- Coding submissions use deterministic test-case evaluation rather than LLM-based grading.

## Related Components

| Component | Responsibility |
|---|---|
| [TalentPrep Monorepo](https://github.com/Kata-rahul15/TalentPrep-Microservices) | Backend microservices and shared repository |
| [API Gateway](../api-gateway/README.md) | Routing, authentication validation, and request security |
| [Authentication Service](../Authentication-Service/README.md) | User authentication, OAuth2, JWT, and account management |
| [Resume-RAG-Service](../Resume-RAG-Service/README.md) | Resume intelligence, AI Career Agent, RAG, and job discovery |
| [Frontend](../frontend/README.md) | React-based career platform interface |

---

**Part of TalentPrep — An AI-Powered, Microservices-Based Career Platform.**