# TalentPrep Service Integration Contract

## 1. Internal Authentication Standard
All service-to-service HTTP calls (`Payment ↔ Auth`, `Resume → Payment`, `Interview → Payment`) carry:
- `X-Internal-Service-Name`: calling service identifier (`payment-service`, `resume-rag-service`, `interview-service`)
- `X-Internal-Service-Token`: shared high-entropy token verified in constant time via `MessageDigest.isEqual`.

## 2. Auth Service Integration
- `POST /api/auth/internal/entitlements/sync` — Idempotent consumer deduplicated by `eventId` in `auth_entitlement_events`, updating `tbl_users` (`plan_code`, `entitlement_version`, `entitlement_expires_at`).
- `POST /api/auth/internal/usage/sync` — Idempotent consumer deduplicated by `eventId` in `auth_usage_sync_events`, accumulating user AI usage counters (`ai_requests_used`, `ai_tokens_used`, `ai_cost_usd`, `usage_period_start`, `usage_period_end`) in `tbl_users` without double-counting retries.
- `GET /api/auth/internal/users?query=` — Read-only user directory search for Admin Billing Console (includes entitlement and synced AI usage fields).

## 3. Resume-RAG-Service Integration
- **Quota Enforcement:** `ResumeService.uploadResume` reserves `RESUME_UPLOAD` quota before persistence, consumes once upload is accepted/ready, and releases on internal upload/processing failure.
- **AI Token Metering & Cost Calculation:** Captures Spring AI `ChatResponse.getMetadata().getUsage()` via `AiUsageCaptureAdvisor` and embedding `EmbeddingResponseMetadata.getUsage()` via `MeteredEmbeddingModel` across `ResumeAiAnalyzer`, `ResumeAgentService`, `ResumeRagService`, `ResumeKnowledgeService`, `ResumeProcessingService`, and `JobMatchingProcessingService`. `AiCostCalculationService` (inside `Resume-RAG-Service`) calculates actual provider costs asynchronously after commit, persists them in `resume_ai_usage_outbox`, and delivers calculated batches to `POST /internal/payments/usage/batch`.

## 4. Interview-Service Integration
- **Quota Enforcement:** `EntitlementService` delegates `INTERVIEW_SESSION` reserve/consume/release to `Payment-Service` when `talentprep.billing.remote-enforced=true`, with local `interview_usage` fallback preserved when disabled.
- **AI Token Metering & Cost Calculation:** Captures Spring AI token usage per distinct LLM invocation (`PRIMARY_QUESTION_GENERATION`, `NEXT_QUESTION_PREPARATION`, `CODING_QUESTION_GENERATION`, `ANSWER_EVALUATION`, `FOLLOW_UP_DECISION`, `FOLLOW_UP_QUESTION_GENERATION`) via `InterviewAiUsageCaptureAdvisor`. `AiCostCalculationService` (inside `Interview-Service`) calculates actual provider costs asynchronously after commit, persists them in `interview_ai_usage_outbox` with `interviewId`, `answerId`, `questionId`, and `evaluationTaskId`, and delivers calculated batches to `POST /internal/payments/usage/batch`.
