# TalentPrep Resume-RAG-Service

Resume intelligence, retrieval-augmented generation (RAG), AI Career Agent, job matching, resume builder, and job discovery microservice for TalentPrep, built with Java 17, Spring Boot, Spring AI, Apache Tika, PostgreSQL with `pgvector`, Redis, Google Gemini Embeddings, Groq-hosted LLMs, and SerpApi.

## Role in TalentPrep Architecture

`Resume-RAG-Service` runs on port `8082` behind the [API Gateway](../api-gateway/README.md), serving browser requests routed from `/api/resumes/**` and `/api/job-descriptions/**`, as well as authenticated internal service-to-service requests from [interview-service](../interview-service/README.md).

- **Gateway Identity Propagation:** Browser requests arrive with Gateway-injected `X-Authenticated-User-Id` (or fallback `X-User-Id`) headers after JWT validation; every controller enforces user ownership of resumes and job descriptions.
- **Internal Service Authentication:** `InternalServiceAuthenticationFilter` validates calls bearing `X-Internal-Service-Name: interview-service` and `X-Internal-Service-Token` against `INTERVIEW_TO_RESUME_INTERNAL_TOKEN` using constant-time `MessageDigest.isEqual` comparison.
- **PostgreSQL + `pgvector`:** Stores resume metadata, structured resume sections, ATS evaluations, job descriptions, job match records, resume builder snapshots and versions, AI agent conversation history, and 768-dimension vector chunks.
- **File Storage:** Pluggable `FileStorageService` supporting local filesystem storage (`local` profile, `./uploads/resumes`) and Supabase Storage (`prod` profile).
- **Redis:** Caches Google Jobs search results and job detail lookups to minimize repeated SerpApi calls.

## Implemented Features

### 1. Resume Ingestion, Parsing, and Structured Analysis

- **Upload & Validation (`POST /api/resumes/upload`):** Accepts `PDF`, `DOC`, and `DOCX` files up to 10 MB (`ResumeFileValidator`), stores the raw document via `FileStorageService`, and triggers background processing (`@Async("resumeProcessingExecutor")`).
- **Text Extraction (`ResumeParser`):** Extracts and normalizes text from uploaded resumes using Apache Tika.
- **Single-Shot Structured AI Analysis (`ResumeAiAnalyzer`):** Uses a dedicated `resumeAnalysisChatClient` backed by Groq (`openai/gpt-oss-120b` by default) to extract contact details, professional summary, skills, education, work experience, projects, certifications, achievements, general ATS evaluation scores/suggestions, and up to two evidence-backed `targetRoles` in one persisted pass.
- **DB-Backed Read Endpoints:** `/overview`, `/details`, `/ats-analysis`, and `/profile` read persisted PostgreSQL records without triggering additional LLM calls.

### 2. Vector Indexing and RAG (`ResumeKnowledgeService`, `ResumeRagService`)

- Splits normalized resume text into overlapping chunks (`ResumeChunker`, `ResumeChunk`).
- Embeds chunks with Google GenAI (`gemini-embedding-001`, 768 dimensions) and stores them in PostgreSQL `pgvector` via Spring AI `VectorStore`.
- Supports semantic similarity retrieval (`top-k` and `similarity-threshold` configurable) and direct RAG Q&A (`POST /api/resumes/chat`).

### 3. AI Career Agent (`ResumeAgentService`, `ResumeAgentTools`)

- Conversational career assistant (`POST /api/resumes/{resumeId}/agent/chat`) using the primary Spring AI `ChatClient` (Groq `qwen/qwen3.8-27b` by default) with server-side Spring AI `@Tool` functions:
  - `getResumeProfile`: Reads the user's structured `ResumeProfile`.
  - `searchResumeEvidence`: Runs semantic vector search against the selected resume (`pgvector`), with per-request duplicate query deduplication.
  - `searchJobs`: Queries Google Jobs via `JobSearchService` using role-oriented queries.
  - `findJobsForMe`: Searches live openings for the resume's persisted `targetRoles`.
  - `getJobDetails`: Retrieves details for a specific SerpApi `job_id`.
- Enforces read-only suggestions (`requiresUserApproval: true`), a per-request cap of 5 tool invocations, prompt-injection safeguards treating resume text as untrusted data, and bounded 12-message short-term memory in PostgreSQL (`ResumeAgentMessage`, clearable via `DELETE /api/resumes/{resumeId}/agent/conversations/{conversationId}`).

### 4. Personalized Job Discovery (`JobSearchController`, `JobSearchService`)

- **Manual Search (`GET /api/resumes/jobs/search`):** Normalizes queries via `JobSearchQueryPolicy`, checks Redis cache (`jobs:search:v1:*`), queries SerpApi `google_jobs` on cache miss (with at most one broader fallback query if no results are returned), and caches results (default TTL 30 minutes).
- **AI Find Jobs for Me (`GET /api/resumes/jobs/for-me`):** Loads the active resume's stored `targetRoles`, searches each role independently via SerpApi/Redis, and merges and deduplicates the listings.
- **Job Details (`GET /api/resumes/jobs/{jobId}`):** Retrieves and caches individual job listings (`google_jobs_listing`, `jobs:details:v1:*`).

### 5. Job Descriptions and Async Resume-to-Job Matching

- **Job Descriptions CRUD (`/api/job-descriptions`):** Create, list, view, and delete user-owned job descriptions.
- **Async Job Matching (`POST /api/resumes/{resumeId}/match`, `GET /api/resumes/{resumeId}/match/{matchId}`):** Extracts structured job requirements, matches them against resume vector evidence (`JobMatchingProcessingService`), and computes weighted match scores (`required-skills-weight: 0.60`, `preferred-skills-weight: 0.20`, `responsibilities-weight: 0.20`).

### 6. Resume Builder and Version History

- **Builder (`/api/resumes/builder`, `/api/resumes/{resumeId}/builder`):** Creates new builder-native resumes or reads/updates structured JSON builder content (`ResumeSection.builderContent`), deriving initial builder structure from parsed resume sections when needed.
- **Versioning (`/api/resumes/{resumeId}/versions`):** Creates labeled snapshots (`ResumeVersion`), lists version history, and restores previous versions.

## REST API Reference

### Health

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/health` | Service health check (`"Resume Service UP and Running"`) |

### Resumes and Profiles

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/api/resumes/upload` | Upload multipart `file` + `resumeName` and start async ingestion |
| `GET` | `/api/resumes/me` | List all resumes belonging to the authenticated user |
| `GET` | `/api/resumes/{resumeId}` | Get resume metadata and processing status |
| `GET` | `/api/resumes/{resumeId}/download` | Download stored resume file |
| `PATCH` | `/api/resumes/{resumeId}` | Update resume metadata |
| `DELETE` | `/api/resumes/{resumeId}` | Delete resume, sections, evaluations, chunks, and stored file |
| `GET` | `/api/resumes/details` | Get full structured details for active/latest resume |
| `GET` | `/api/resumes/{resumeId}/details` | Get full structured details for a specific resume |
| `GET` | `/api/resumes/overview` | Get dashboard overview for active/latest resume |
| `GET` | `/api/resumes/{resumeId}/overview` | Get dashboard overview for a specific resume |
| `GET` | `/api/resumes/ats-analysis` | Get persisted general ATS evaluation for active/latest resume |
| `GET` | `/api/resumes/{resumeId}/ats-analysis` | Get persisted general ATS evaluation for a specific resume |
| `GET` | `/api/resumes/profile` | Get structured `ResumeProfile` (including `targetRoles`) for active resume |
| `GET` | `/api/resumes/{resumeId}/profile` | Get structured `ResumeProfile` for a specific resume |

### RAG, AI Career Agent, Job Search, and Matching

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/api/resumes/chat` | Vector-grounded RAG Q&A against active resume |
| `POST` | `/api/resumes/{resumeId}/agent/chat` | Tool-using AI Career Agent chat |
| `DELETE` | `/api/resumes/{resumeId}/agent/conversations/{conversationId}` | Clear stored agent conversation history |
| `GET` | `/api/resumes/jobs/search` | Search Google Jobs (`q`, `location`, `days`, `limit`) |
| `GET` | `/api/resumes/jobs/for-me` | Personalized job search using persisted `targetRoles` |
| `GET` | `/api/resumes/jobs/{jobId}` | Fetch job details by SerpApi `job_id` |
| `POST` | `/api/job-descriptions` | Save a job description |
| `GET` | `/api/job-descriptions/me` | List saved job descriptions |
| `GET` | `/api/job-descriptions/{id}` | Get a saved job description |
| `DELETE` | `/api/job-descriptions/{id}` | Delete a saved job description |
| `POST` | `/api/resumes/{resumeId}/match` | Start async resume-to-job-description matching (`202 Accepted`) |
| `GET` | `/api/resumes/{resumeId}/match/{matchId}` | Poll or retrieve job match result |

### Resume Builder and Versions

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/api/resumes/builder` | Create a new builder resume |
| `GET` | `/api/resumes/{resumeId}/builder` | Load builder JSON content (or derive from parsed sections) |
| `PUT` | `/api/resumes/{resumeId}/builder` | Save builder JSON content |
| `POST` | `/api/resumes/{resumeId}/versions` | Save a version snapshot |
| `GET` | `/api/resumes/{resumeId}/versions` | List resume versions |
| `POST` | `/api/resumes/{resumeId}/versions/{versionId}/restore` | Restore a saved version snapshot |

## Technology Stack

- **Language & Runtime:** Java 17 (`pom.xml`), Eclipse Temurin 21 (`Dockerfile`)
- **Framework:** Spring Boot `4.1.0`, Spring AI `2.0.0`
- **AI Integrations:**
  - `spring-ai-starter-model-openai` -> Groq OpenAI-compatible API (`qwen/qwen3.8-27b` for agent/RAG/matching, `openai/gpt-oss-120b` for resume analysis)
  - `spring-ai-starter-model-google-genai-embedding` -> Google Gemini (`gemini-embedding-001`, 768 dimensions)
  - `spring-ai-starter-vector-store-pgvector` -> PostgreSQL `pgvector`
- **Document Parsing:** Apache Tika `2.9.2` (`tika-core`, `tika-parsers-standard-package`)
- **Database & Cache:** PostgreSQL (Hibernate `ddl-auto: update`), Spring Data JPA, Spring Data Redis
- **Storage:** Local filesystem (`local` profile) or Supabase Storage REST API (`prod` profile)
- **External Search:** SerpApi (`google_jobs` and `google_jobs_listing`)
- **Build:** Maven Wrapper (`./mvnw`)

## Configuration

| Variable | Description | Default |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | Active profile (`local` or `prod`) | `local` |
| `DB_URL` | PostgreSQL JDBC URL (with `pgvector` enabled) | Required |
| `DB_USERNAME` | Database username | Required |
| `DB_PASSWORD` | Database password | Required |
| `GROQ_API_KEY` | Groq API key for both agent and resume analysis models | Required |
| `QWEN_BASE_URL` | OpenAI-compatible base URL for primary chat model | `https://api.groq.com/openai/v1` |
| `QWEN_AGENT_MODEL` | Model for agent, RAG, and matching | `qwen/qwen3.8-27b` |
| `GROQ_BASE_URL` | OpenAI-compatible base URL for resume analysis | `https://api.groq.com/openai/v1` |
| `RESUME_AI_MODEL` | Model for structured resume analysis | `openai/gpt-oss-120b` |
| `GEMINI_API_KEY` | Google GenAI key for embeddings | Required |
| `GEMINI_EMBEDDING_MODEL` | Embedding model name | `gemini-embedding-001` |
| `GEMINI_EMBEDDING_DIMENSIONS` | Vector embedding dimensions | `768` |
| `RAG_TOP_K` | Vector search top-k results | `5` |
| `RAG_SIMILARITY_THRESHOLD` | Minimum vector similarity score | `0.40` (local profile overrides `0.50`) |
| `redis_host` | Redis host | `localhost` |
| `redis_port` | Redis port | `6379` |
| `redis_username` | Redis username | Empty |
| `redis_password` | Redis password | Empty |
| `SERPAPI_API_KEY` | SerpApi API key | Empty |
| `SERPAPI_COUNTRY` | Default job search country code | `in` |
| `JOB_SEARCH_CACHE_ENABLED` | Enable Redis caching for job search | `true` |
| `JOB_SEARCH_CACHE_TTL_MINUTES` | Job search cache TTL in minutes | `30` |
| `STORAGE_TYPE` | `local` or `supabase` | `local` (in `local`), `supabase` (in `prod`) |
| `SUPABASE_URL` | Supabase project URL (`prod` / `supabase` storage) | Required when `STORAGE_TYPE=supabase` |
| `SUPABASE_SERVICE_KEY` | Supabase service role key | Required when `STORAGE_TYPE=supabase` |
| `SUPABASE_RESUME_BUCKET` | Supabase Storage bucket name | `Resumes` |
| `INTERVIEW_TO_RESUME_INTERNAL_TOKEN` | Shared internal secret for `interview-service` | Empty |

## Local Development and Build

### Prerequisites

- Java 17+
- PostgreSQL with the `vector` (`pgvector`) extension enabled
- Redis instance
- Groq API key, Google Gemini API key, and SerpApi key (for job search)

### Run Tests and Build

```bash
./mvnw test
./mvnw clean package
```

### Run Locally

```bash
./mvnw spring-boot:run
```

The service listens on port `8082` by default.

### Docker Deployment

`Dockerfile` uses `eclipse-temurin:21-jdk` to build the JAR and `eclipse-temurin:21-jre` to run it (`-Dserver.port=${PORT:-8080}`).

```bash
docker build -t talentprep-resume-service .
docker run -p 8082:8082 -e PORT=8082 --env-file .env talentprep-resume-service
```

## Related Repositories

- Backend Monorepo: [Kata-rahul15/TalentPrep-Microservices](https://github.com/Kata-rahul15/TalentPrep-Microservices)
- Frontend Client: [Kata-rahul15/TalentPrep-Frontend](https://github.com/Kata-rahul15/TalentPrep-Frontend)
- Sibling Services: [API Gateway](../api-gateway/README.md), [Authentication-Service](../Authentication-Service/README.md), [interview-service](../interview-service/README.md), [frontend](../frontend/README.md)
