# AI Usage Metering, Cost Calculation & Batch Accounting

## 1. Responsibility Boundaries (No New Microservices)
- **`AiCostCalculationService`** is an internal business service within **`Resume-RAG-Service`** and **`Interview-Service`**. It owns token metadata validation, versioned pricing resolution, `BigDecimal` cost calculation, and durable local outbox persistence.
- **`UsageJobSchedulingService`** is an internal business service within **`Payment-Service`**. It owns durable usage ingestion, validation of upstream monetary values, batch creation, scheduling, idempotent batch execution, ledger posting, reconciliation, and outbox syncing to **`Authentication-Service`**.
- **No new microservices** were introduced (no standalone AI Cost Service and no standalone Job Scheduling Service).

## 2. Separation of Concerns
- **Subscription Entitlement:** Controls user access tier (`FREE`, `PRO`, `PRO_PLUS`) across `Payment-Service` and `Authentication-Service`.
- **Feature Quota:** Counts business actions (`RESUME_UPLOAD`, `INTERVIEW_SESSION`) via atomic reservations in `Payment-Service`.
- **Internal AI Provider Cost:** Tracks actual token consumption (`inputTokens`, `outputTokens`, `cachedInputTokens`, `otherTokens`, `totalTokens`) and actual USD provider cost calculated upstream inside `Resume-RAG-Service` and `Interview-Service`.

## 3. Token Cost Formula (Inside `Resume-RAG-Service` & `Interview-Service`)
```text
Billable Uncached Input = max(0, inputTokens - cachedInputTokens)
Input Cost              = (Billable Uncached Input / 1,000,000) * inputRatePerMillion
Cached Input Cost       = (cachedInputTokens / 1,000,000) * cachedInputRatePerMillion
Output Cost             = (outputTokens / 1,000,000) * outputRatePerMillion
Other Token Cost        = (otherTokens / 1,000,000) * otherTokenRatePerMillion
Total Cost              = Input Cost + Output Cost + Cached Input Cost + Other Token Cost
```
- All calculations use `BigDecimal` (12-scale intermediate division, `RoundingMode.HALF_UP` to 8 decimal places).
- Cached tokens are subtracted from `inputTokens` so they are never double-counted.
- When pricing is missing or provider token metadata is unavailable (`METADATA_UNAVAILABLE`), `AiCostCalculationService` marks the record `UNPRICED` with `null` monetary values and preserves token counts for reconciliation — prices and tokens are never fabricated.

## 4. End-to-End AI Usage & Cost Flow

```mermaid
flowchart LR
    ResumeAI["Resume-RAG-Service\nAiUsageCaptureAdvisor\nMeteredEmbeddingModel"] --> ResumeCost["AiCostCalculationService\n(inside Resume-RAG-Service)"]
    ResumeCost --> ResumeOutbox[("resume_ai_usage_outbox")]
    ResumeOutbox -->|"POST /internal/payments/usage/batch"| PaymentIngest

    InterviewAI["Interview-Service\nInterviewAiUsageCaptureAdvisor"] --> InterviewCost["AiCostCalculationService\n(inside Interview-Service)"]
    InterviewCost --> InterviewOutbox[("interview_ai_usage_outbox")]
    InterviewOutbox -->|"POST /internal/payments/usage/batch"| PaymentIngest

    PaymentIngest["Payment-Service\nUsageJobSchedulingService"] --> UsageDB[("ai_usage_records\nusage_batches\nusage_batch_items\nai_cost_ledger")]
    UsageDB --> PaymentWorker["Payment-Service\nBillingScheduledJobs"]
    PaymentWorker -->|"Outbox POST /api/auth/internal/usage/sync"| AuthSvc["Authentication-Service\nInternalEntitlementController"]
```

## 5. Resume-RAG-Service & Interview-Service Cost Calculation Flows

```mermaid
flowchart TD
    R1["AI Feature Executes\n(Analysis, ATS, RAG, Agent, JobMatch, Embeddings)"] --> R2["Provider Response + Usage Metadata"]
    R2 --> R3["AiUsageCaptureAdvisor / MeteredEmbeddingModel\nCapture tokens, durationMs, metadataSource"]
    R3 --> R4["AiUsageOutboxService\nPersist durable outbox (REQUIRES_NEW)"]
    R4 --> R5["afterCommit -> AiCostCalculationService\n(usageCalculationExecutor)"]
    R5 --> R6{"Pricing & Metadata\nAvailable?"}
    R6 -- "Yes" --> R7["BigDecimal Cost Calculation\nstatus = CALCULATED"]
    R6 -- "No" --> R8["Preserve Tokens, Null Costs\nstatus = UNPRICED"]
    R7 --> R9["Async Batch Delivery\n-> Payment-Service"]
    R8 --> R9
```

```mermaid
flowchart TD
    I1["Interview Answer / Question Turn"] --> I2["Distinct LLM Calls\n(Evaluation | Follow-up Decision | Next Question | Coding Fallback)"]
    I2 --> I3["InterviewAiUsageCaptureAdvisor\nUnique usageId + interviewId/answerId/questionId/taskId"]
    I3 --> I4["InterviewAiUsageOutboxService\nPersist durable outbox (REQUIRES_NEW)"]
    I4 --> I5["afterCommit -> AiCostCalculationService\n(usageCalculationExecutor)"]
    I5 --> I6["Update outbox with input/output/cached/totalCost\n& pricingVersion"]
    I6 --> I7["Async Batch Delivery\n-> Payment-Service"]
```

## 6. Payment-Service Persistence, Batch Scheduling & Auth Integration

```mermaid
flowchart TD
    P1["Receive Batch Payload\nPOST /internal/payments/usage/batch"] --> P2["UsageJobSchedulingService.ingestBatch\nValidate sourceService, usageId, tokens, costs"]
    P2 --> P3["Persist ai_usage_records\nUNIQUE (usage_id), batch_status = RECEIVED"]
    P3 --> P4["USAGE_BATCH_SCHEDULING\nGroup unbatched records by sourceService\nCreate usage_batches (SCHEDULED) + usage_batch_items"]
    P4 --> P5["USAGE_BATCH_PROCESSING\nClaim batch via PESSIMISTIC_WRITE lease"]
    P5 --> P6["Post ai_cost_ledger idempotently\nUNIQUE (usage_id)"]
    P6 --> P7["Enqueue USAGE_SYNC in outbox_events\nMark usage_batches COMPLETED"]
    P7 --> P8["OUTBOX_DELIVERY\nPOST /api/auth/internal/usage/sync"]
    P8 --> P9["Authentication-Service\nDeduplicate via auth_usage_sync_events\nUpdate tbl_users counters"]
```

## 7. Failure, Retry & Reconciliation Flow

```mermaid
flowchart TD
    F1["Downstream Failure\n(Payment-Service or Auth-Service unreachable)"] --> F2{"Attempts < Max?"}
    F2 -- "Yes" --> F3["Increment attempts\nCompute exponential backoff nextAttemptAt\nStatus = PENDING / RETRY_PENDING"]
    F3 --> F4["Scheduled Worker Picks Up Due Record/Batch"]
    F2 -- "No" --> F5["Mark FAILED / DEAD_LETTER\nLog ERROR with correlation & usageId/batchId"]
    F5 --> F6["Reconciliation Job\nRecover expired leases, re-queue dead letters,\nflag UNPRICED records"]
```
