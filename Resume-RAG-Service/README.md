# TalentPrep Resume-RAG-Service

**AI-Powered Resume Intelligence, Career Assistance & Job Matching | Java 17 | Spring AI**

The **Resume-RAG-Service** is the core AI-driven career intelligence microservice of [TalentPrep](https://github.com/Kata-rahul15/TalentPrep-Microservices), an AI-powered, microservices-based career platform.

Built with Java, Spring Boot, and Spring AI, the service transforms uploaded resumes into structured career profiles, generates AI-powered insights, enables context-aware resume conversations, assists users through an AI Career Agent, discovers relevant job opportunities, and evaluates compatibility between resumes and job descriptions.

It combines document processing, Large Language Models (LLMs), vector embeddings, semantic retrieval, tool-calling AI agents, asynchronous processing, and external job-search APIs to deliver personalized career assistance.

## Key Features

### 1. Intelligent Resume Processing and AI Analysis

Transforms uploaded resumes into structured, searchable career profiles.

- **Resume Upload:** Accepts PDF, DOC, and DOCX files up to 10 MB.
- **Document Parsing:** Extracts and normalizes resume content using Apache Tika.
- **Asynchronous Processing:** Processes uploaded documents in the background using Spring's asynchronous execution, allowing upload requests to return without waiting for the entire AI pipeline.
- **Structured AI Extraction:** Uses Groq-hosted LLMs to extract structured information from resumes.
- **Resume Profile Generation:** Extracts contact details, professional summaries, skills, education, work experience, projects, certifications, and achievements.
- **ATS Evaluation:** Generates general ATS-oriented resume scores, evaluations, and improvement suggestions.
- **Target Role Identification:** Identifies up to two evidence-backed career roles based on the candidate's resume.
- **Persistent Analysis:** Stores extracted information and analysis results so subsequent dashboard and profile requests do not require additional LLM calls.

### 2. Retrieval-Augmented Generation (RAG)

Implements a resume-grounded question-answering pipeline using vector embeddings and semantic search.

- **Document Chunking:** Splits normalized resume text into overlapping chunks to preserve context across sections.
- **Embedding Generation:** Generates semantic embeddings using Google's Gemini embedding model.
- **Vector Storage:** Stores resume embeddings in PostgreSQL using the `pgvector` extension and Spring AI Vector Store.
- **Semantic Retrieval:** Retrieves relevant resume content using similarity-based search with configurable top-k and similarity thresholds.
- **Context-Aware Answers:** Uses retrieved resume evidence to provide context-grounded answers rather than relying solely on general LLM knowledge.
- **Resume Q&A:** Supports conversational queries against the active resume through the RAG endpoint.

This enables users to ask questions about their own experience, qualifications, projects, and skills using the content of their uploaded resumes as the retrieval context.

### 3. AI Career Agent with Tool Calling

Provides a conversational AI Career Agent capable of accessing application data and invoking server-side tools to assist with career-related tasks.

The agent uses Spring AI tool calling to combine LLM reasoning with controlled application capabilities.

**Available AI tools:**

- **`getResumeProfile`** — Retrieves the user's structured resume profile.
- **`searchResumeEvidence`** — Performs semantic vector search to retrieve relevant evidence from the selected resume.
- **`searchJobs`** — Searches external job listings using role-oriented search queries.
- **`findJobsForMe`** — Discovers job opportunities based on the target roles identified during resume analysis.
- **`getJobDetails`** — Retrieves detailed information about a specific job listing.

**Agent capabilities:**

- Personalized career guidance based on resume data.
- Resume improvement suggestions supported by retrieved resume evidence.
- Skill-gap insights and career direction recommendations.
- Role-oriented job discovery through tool execution.
- Job detail retrieval for further analysis.
- Short-term conversational memory persisted in PostgreSQL.
- Conversation history management with the ability to clear stored conversations.

The agent uses server-side tools rather than directly granting the model unrestricted access to application services. Tool execution is bounded, duplicate evidence queries are deduplicated per request, and resume content is treated as untrusted input to reduce prompt-injection risks.

### 4. Personalized Job Discovery

Integrates SerpApi's Google Jobs search to discover job opportunities based on user queries and resume-derived career profiles.

- **Job Search:** Searches Google Jobs using role, location, experience-related search queries, and supported filters.
- **Personalized Job Discovery:** Searches for opportunities based on the candidate's stored target roles.
- **Multi-Role Search:** Searches identified target roles independently and combines the resulting listings.
- **Duplicate Removal:** Merges and deduplicates job listings across multiple searches.
- **Job Details:** Retrieves individual job listing details using the provider's job identifier.
- **Redis Caching:** Caches search results and job details to reduce repeated external API requests.
- **Fallback Search:** Executes a broader fallback query when the initial search produces no results.

### 5. Resume-to-Job Description Matching

Provides resume-based compatibility analysis against saved job descriptions.

- **Job Description Management:** Create, retrieve, list, and delete user-owned job descriptions.
- **Asynchronous Matching:** Starts resume-to-job matching as a background task and allows clients to retrieve results separately.
- **Requirement Extraction:** Uses AI to identify and structure job requirements.
- **Semantic Resume Evidence:** Retrieves relevant resume evidence through vector similarity search.
- **Weighted Matching:** Evaluates resume compatibility using configurable weighted components.

| Matching Component | Weight |
|---|---:|
| Required Skills | 60% |
| Preferred Skills | 20% |
| Responsibilities | 20% |
| **Total** | **100%** |

The matching process combines structured requirements with semantic evidence from the candidate's resume to produce a weighted compatibility evaluation.

### 6. Resume Builder and Version Management

Supports structured resume creation and editing beyond the original uploaded document.

- **Builder-Native Resumes:** Creates resumes using structured builder content.
- **Resume Conversion:** Derives initial builder structure from previously parsed resume sections where applicable.
- **Structured Editing:** Reads and updates resume content stored as structured JSON.
- **Version Snapshots:** Saves labeled versions of resume content.
- **Version History:** Retrieves previously saved resume snapshots.
- **Version Restoration:** Restores a resume from a selected historical snapshot.

This enables users to iteratively improve and manage their resume content without losing previously saved versions.

## Role in TalentPrep Architecture

The Resume-RAG-Service is responsible for resume intelligence, AI-powered career assistance, job discovery, and resume-to-job matching within the TalentPrep microservices architecture.

It runs on port `8082` behind the [API Gateway](../api-gateway/README.md), which routes frontend requests to the service. It also supports authenticated internal communication with the [Interview Service](../interview-service/README.md) for resume-related data retrieval.

**Core integrations:**

- **API Gateway:** Routes resume and job-description requests and propagates authenticated user identity.
- **Authentication Service:** Provides the identity context validated by the API Gateway.
- **Interview Service:** Supports authenticated internal resume retrieval for interview-related workflows.
- **PostgreSQL + pgvector:** Stores resume data, structured profiles, AI analysis, vector embeddings, job records, agent conversations, builder content, and version snapshots.
- **Redis:** Caches job searches and job details.
- **Supabase Storage:** Stores uploaded resume files in production.
- **Groq:** Hosts LLMs for resume analysis, RAG, Career Agent interactions, and matching.
- **Google Gemini:** Generates embeddings for semantic resume retrieval.
- **SerpApi:** Provides Google Jobs search and job listing details.

### Identity and Data Isolation

- Browser requests are authenticated by the API Gateway.
- Authenticated user identity is propagated through gateway-injected headers.
- Controllers enforce ownership of resumes and job descriptions.
- **Internal Interview Service requests are authenticated using a dedicated service token.**
- **Internal service authentication uses constant-time token comparison.**

### AI Usage Metering & Cost Calculation

- **`AiUsageCaptureAdvisor` & `MeteredEmbeddingModel`:** Captures provider-reported token usage (`inputTokens`, `outputTokens`, `cachedInputTokens`, `otherTokens`, `totalTokens`), request duration, and `metadataSource` across Resume Analysis/ATS, RAG Q&A, AI Career Agent, Job Matching, and Google Gemini embedding calls.
- **`AiCostCalculationService`:** Business service inside `Resume-RAG-Service` (not a separate microservice) that resolves configurable model pricing (`talentprep.ai.pricing.*`), computes `BigDecimal` costs without double-counting cached tokens, marks missing pricing/metadata `UNPRICED`, and persists calculated usage to `resume_ai_usage_outbox`.
- **`AiUsageOutboxService`:** Schedules post-commit cost calculation and delivers calculated usage batches asynchronously to `Payment-Service` (`POST /internal/payments/usage/batch`) with exponential backoff retries.

## AI and Data Processing Pipeline

### Resume Ingestion Pipeline

1. The client uploads a resume document.
2. The service validates the file type and size.
3. The original document is stored using the configured storage provider.
4. Resume text is extracted and normalized using Apache Tika.
5. The extracted text is passed to the resume-analysis LLM.
6. Structured profile information and ATS evaluation results are generated.
7. Resume text is split into overlapping chunks.
8. Chunks are embedded using Gemini Embeddings.
9. Embeddings and associated resume data are persisted in PostgreSQL with pgvector.
10. The resume becomes available for profile retrieval, RAG, career assistance, job matching, and builder workflows.

### AI Career Agent Workflow

1. The user sends a message in the context of a selected resume.
2. The agent loads the relevant conversation history.
3. The LLM evaluates the request and determines whether application tools are required.
4. The selected server-side tools retrieve profile data, resume evidence, job listings, or job details.
5. Retrieved data is returned to the agent as tool context.
6. The agent generates a contextual response.
7. The conversation is persisted for subsequent interactions.

## REST API Reference

All resume and job-description requests are routed through the API Gateway.

### Health

| Method | Endpoint | Description |
|---|---|---|
| GET | `/health` | Service health check |

### Resume Management and Analysis

| Method | Endpoint | Description |
|---|---|---|
| POST | `/api/resumes/upload` | Upload a resume and start asynchronous processing |
| GET | `/api/resumes/me` | Retrieve all resumes owned by the authenticated user |
| GET | `/api/resumes/{resumeId}` | Retrieve resume metadata and processing status |
| GET | `/api/resumes/{resumeId}/download` | Download the original uploaded resume |
| PATCH | `/api/resumes/{resumeId}` | Update resume metadata |
| DELETE | `/api/resumes/{resumeId}` | Delete resume data and associated stored resources |
| GET | `/api/resumes/details` | Retrieve structured details of the active/latest resume |
| GET | `/api/resumes/{resumeId}/details` | Retrieve structured details of a selected resume |
| GET | `/api/resumes/overview` | Retrieve resume dashboard overview |
| GET | `/api/resumes/{resumeId}/overview` | Retrieve overview for a specific resume |
| GET | `/api/resumes/ats-analysis` | Retrieve persisted ATS analysis |
| GET | `/api/resumes/{resumeId}/ats-analysis` | Retrieve ATS analysis for a selected resume |
| GET | `/api/resumes/profile` | Retrieve active resume profile and target roles |
| GET | `/api/resumes/{resumeId}/profile` | Retrieve profile for a selected resume |

### RAG and AI Career Agent

| Method | Endpoint | Description |
|---|---|---|
| POST | `/api/resumes/chat` | Ask questions using resume-grounded RAG |
| POST | `/api/resumes/{resumeId}/agent/chat` | Interact with the tool-using AI Career Agent |
| DELETE | `/api/resumes/{resumeId}/agent/conversations/{conversationId}` | Delete stored conversation history |

### Job Discovery and Job Details

| Method | Endpoint | Description |
|---|---|---|
| GET | `/api/resumes/jobs/search` | Search external job listings |
| GET | `/api/resumes/jobs/for-me` | Discover jobs based on resume target roles |
| GET | `/api/resumes/jobs/{jobId}` | Retrieve job listing details |

### Job Description and Matching

| Method | Endpoint | Description |
|---|---|---|
| POST | `/api/job-descriptions` | Save a job description |
| GET | `/api/job-descriptions/me` | Retrieve saved job descriptions |
| GET | `/api/job-descriptions/{id}` | Retrieve a saved job description |
| DELETE | `/api/job-descriptions/{id}` | Delete a saved job description |
| POST | `/api/resumes/{resumeId}/match` | Start asynchronous resume-to-job matching |
| GET | `/api/resumes/{resumeId}/match/{matchId}` | Retrieve or poll the job match result |

### Resume Builder and Version History

| Method | Endpoint | Description |
|---|---|---|
| POST | `/api/resumes/builder` | Create a builder-native resume |
| GET | `/api/resumes/{resumeId}/builder` | Retrieve structured builder content |
| PUT | `/api/resumes/{resumeId}/builder` | Update structured builder content |
| POST | `/api/resumes/{resumeId}/versions` | Create a labeled resume version |
| GET | `/api/resumes/{resumeId}/versions` | Retrieve resume version history |
| POST | `/api/resumes/{resumeId}/versions/{versionId}/restore` | Restore a historical resume version |

## Technology Stack

| Category | Technology |
|---|---|
| Language | Java 17 |
| Framework | Spring Boot 4.1.0 |
| AI Framework | Spring AI 2.0.0 |
| LLM Provider | Groq OpenAI-Compatible API |
| Resume Analysis Model | `openai/gpt-oss-120b` |
| Career Agent / RAG / Matching Model | `qwen/qwen3.8-27b` |
| Embedding Model | Google Gemini `gemini-embedding-001` |
| Embedding Dimensions | 768 |
| Vector Database | PostgreSQL + pgvector |
| Persistence | Spring Data JPA, Hibernate |
| Caching | Redis, Spring Data Redis |
| Document Parsing | Apache Tika 2.9.2 |
| Job Search API | SerpApi Google Jobs |
| Production File Storage | Supabase Storage |
| Local File Storage | Filesystem |
| Build Tool | Maven Wrapper |
| Deployment Runtime | Eclipse Temurin 21 (Docker) |

## Configuration

The service uses environment variables and Spring configuration profiles to manage database connections, AI integrations, vector search, caching, external APIs, and file storage.

| Variable | Description | Default |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | Active profile | `local` |
| `DB_URL` | PostgreSQL JDBC URL with pgvector | Required |
| `DB_USERNAME` | Database username | Required |
| `DB_PASSWORD` | Database password | Required |
| `GROQ_API_KEY` | Groq API key | Required |
| `QWEN_BASE_URL` | Primary chat API base URL | `https://api.groq.com/openai/v1` |
| `QWEN_AGENT_MODEL` | Agent, RAG, and matching model | `qwen/qwen3.8-27b` |
| `GROQ_BASE_URL` | Resume analysis API base URL | `https://api.groq.com/openai/v1` |
| `RESUME_AI_MODEL` | Resume analysis model | `openai/gpt-oss-120b` |
| `GEMINI_API_KEY` | Google Gemini API key | Required |
| `GEMINI_EMBEDDING_MODEL` | Embedding model | `gemini-embedding-001` |
| `GEMINI_EMBEDDING_DIMENSIONS` | Embedding vector dimensions | `768` |
| `RAG_TOP_K` | Number of retrieved vector results | `5` |
| `RAG_SIMILARITY_THRESHOLD` | Minimum retrieval similarity | `0.40` (local: `0.50`) |
| `redis_host` | Redis hostname | `localhost` |
| `redis_port` | Redis port | `6379` |
| `redis_username` | Redis username | Empty |
| `redis_password` | Redis password | Empty |
| `SERPAPI_API_KEY` | SerpApi API key | Empty |
| `SERPAPI_COUNTRY` | Default job search country code | `in` |
| `JOB_SEARCH_CACHE_ENABLED` | Enable Redis job caching | `true` |
| `JOB_SEARCH_CACHE_TTL_MINUTES` | Job cache TTL | `30` |
| `STORAGE_TYPE` | Storage provider (`local` / `supabase`) | Profile-dependent |
| `SUPABASE_URL` | Supabase project URL | Required for Supabase storage |
| `SUPABASE_SERVICE_KEY` | Supabase service-role key | Required for Supabase storage |
| `SUPABASE_RESUME_BUCKET` | Resume storage bucket | `Resumes` |
| `INTERVIEW_TO_RESUME_INTERNAL_TOKEN` | Interview Service internal authentication secret | Required for internal authentication |

## Local Development

### Prerequisites

- Java 17+
- PostgreSQL with `pgvector` extension enabled
- Redis
- Groq API key
- Google Gemini API key
- SerpApi API key (for job discovery)

### Clone Repository

```bash
git clone https://github.com/Kata-rahul15/TalentPrep-Microservices.git

cd TalentPrep-Microservices/Resume-RAG-Service
```

### Run Tests

```bash
./mvnw test
```

### Build

```bash
./mvnw clean package
```

### Run Locally

```bash
./mvnw spring-boot:run
```

The service runs on port `8082` by default.

## Docker Deployment

The Dockerfile uses a multi-stage build with Eclipse Temurin 21, separating the Maven build environment from the runtime image.

### Build Image

```bash
docker build -t talentprep-resume-service .
```

### Run Container

```bash
docker run -p 8082:8082 \
  -e PORT=8082 \
  --env-file .env \
  talentprep-resume-service
```

The deployment environment must provide the required database, Redis, LLM, embedding, external job search, and storage configuration.

## Security and Data Isolation

- Resume and job-description resources are scoped to the authenticated user.
- User identity is propagated through trusted API Gateway headers.
- Internal Interview Service communication uses a dedicated shared-secret authentication mechanism.
- Internal tokens are compared using constant-time comparison.
- Resume content is treated as untrusted input in AI agent workflows.
- AI agent tool invocation is bounded per request.
- Resume files are stored through a configurable storage abstraction.
- External API credentials and service secrets must be provided through environment configuration.

The service is designed to receive browser traffic through the API Gateway and should not be directly exposed without the required identity and internal-authentication protections.

## Related Components

| Component | Responsibility |
|---|---|
| [TalentPrep Monorepo](https://github.com/Kata-rahul15/TalentPrep-Microservices) | Backend microservices and shared repository |
| [API Gateway](../api-gateway/README.md) | Routing, identity validation, and request security |
| [Authentication Service](../Authentication-Service/README.md) | Registration, authentication, token issuance, and account management |
| [Interview Service](../interview-service/README.md) | AI interview preparation and interview session management |
| [Frontend](../frontend/README.md) | React-based career platform interface |

---

**Part of TalentPrep — An AI-Powered, Microservices-Based Career Platform.**