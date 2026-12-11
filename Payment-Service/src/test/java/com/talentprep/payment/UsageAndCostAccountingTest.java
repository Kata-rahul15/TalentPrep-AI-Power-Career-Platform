package com.talentprep.payment;

import com.talentprep.payment.client.AuthServiceInternalClient;
import com.talentprep.payment.dto.internal.BatchUsageRequest;
import com.talentprep.payment.dto.internal.IngestUsageRequest;
import com.talentprep.payment.dto.internal.UsageIngestionResponse;
import com.talentprep.payment.entity.AiCostLedgerEntry;
import com.talentprep.payment.entity.AiUsageRecord;
import com.talentprep.payment.entity.OutboxEvent;
import com.talentprep.payment.entity.UsageBatch;
import com.talentprep.payment.entity.enums.CostStatus;
import com.talentprep.payment.entity.enums.OutboxStatus;
import com.talentprep.payment.entity.enums.UsageBatchStatus;
import com.talentprep.payment.exception.PaymentException;
import com.talentprep.payment.repository.AiCostLedgerRepository;
import com.talentprep.payment.repository.AiUsageRecordRepository;
import com.talentprep.payment.repository.OutboxEventRepository;
import com.talentprep.payment.repository.UsageBatchItemRepository;
import com.talentprep.payment.repository.UsageBatchRepository;
import com.talentprep.payment.service.OutboxService;
import com.talentprep.payment.service.UsageIngestionService;
import com.talentprep.payment.service.UsageJobSchedulingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("test")
class UsageAndCostAccountingTest {

    @Autowired private UsageIngestionService usageService;
    @Autowired private UsageJobSchedulingService schedulingService;
    @Autowired private AiUsageRecordRepository usageRepository;
    @Autowired private UsageBatchRepository batchRepository;
    @Autowired private UsageBatchItemRepository batchItemRepository;
    @Autowired private AiCostLedgerRepository ledgerRepository;
    @Autowired private OutboxService outboxService;
    @Autowired private OutboxEventRepository outboxRepository;

    @MockitoBean private AuthServiceInternalClient authClient;

    @BeforeEach
    void cleanUp() {
        outboxRepository.deleteAll();
        ledgerRepository.deleteAll();
        batchItemRepository.deleteAll();
        batchRepository.deleteAll();
        usageRepository.deleteAll();
    }

    @Test
    void ingestsCalculatedUsageCreatesBatchesPostsIdempotentLedgerAndSyncsAuth() {
        UUID userId = UUID.randomUUID();
        String usageId1 = "int-" + UUID.randomUUID();
        String usageIdResume = "res-" + UUID.randomUUID();
        String usageIdUnpriced = "res-unpriced-" + UUID.randomUUID();
        Instant ts = Instant.now();

        IngestUsageRequest interviewReq = new IngestUsageRequest(
                usageId1, userId, "INTERVIEW_SERVICE", "AI_INTERVIEW", "ANSWER_EVALUATION",
                "req-1", "sess-1", "sess-1", "ans-1", "q-1", "task-1", null,
                "GROQ", "qwen/qwen3.8-27b",
                10_000L, 2_000L, 0L, 0L, 12_000L, null,
                new BigDecimal("0.00200000"), new BigDecimal("0.00120000"),
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("0.00320000"),
                "USD", "v1-2026-12", "CALCULATED", ts, 240L, "PROVIDER_USAGE",
                true, ts);

        IngestUsageRequest resumeReq = new IngestUsageRequest(
                usageIdResume, userId, "RESUME_RAG_SERVICE", "RESUME_ANALYSIS", "ANALYZE_AND_ATS",
                "req-2", null, null, null, null, null, "resume-1",
                "GROQ", "openai/gpt-oss-120b",
                4_000L, 1_000L, 0L, 0L, 5_000L, null,
                new BigDecimal("0.00060000"), new BigDecimal("0.00060000"),
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("0.00120000"),
                "USD", "v1-2026-12", "CALCULATED", ts, 350L, "PROVIDER_USAGE",
                true, ts);

        IngestUsageRequest unpricedReq = new IngestUsageRequest(
                usageIdUnpriced, userId, "RESUME_RAG_SERVICE", "RESUME_RAG", "RAG_QA",
                "req-3", null, null, null, null, null, "resume-1",
                "GROQ", "unknown-model-v9",
                500L, 100L, 0L, 0L, 600L, null,
                null, null, null, null, null,
                null, null, "UNPRICED", ts, 120L, "PROVIDER_USAGE",
                true, ts);

        BatchUsageRequest batch = new BatchUsageRequest(List.of(interviewReq, interviewReq, resumeReq, unpricedReq));

        UsageIngestionResponse resp = usageService.ingestBatch(batch);
        assertThat(resp.acceptedCount()).isEqualTo(3);
        assertThat(resp.duplicateCount()).isEqualTo(1);

        // Verify upstream calculated cost is preserved verbatim (Payment-Service does NOT recalculate)
        AiUsageRecord savedInterview = usageRepository.findByUsageId(usageId1).orElseThrow();
        assertThat(savedInterview.getCostStatus()).isEqualTo(CostStatus.CALCULATED);
        assertThat(savedInterview.getCostAmount()).isEqualByComparingTo(new BigDecimal("0.00320000"));
        assertThat(savedInterview.getBatchStatus()).isEqualTo(UsageBatchStatus.RECEIVED);

        AiUsageRecord savedUnpriced = usageRepository.findByUsageId(usageIdUnpriced).orElseThrow();
        assertThat(savedUnpriced.getCostStatus()).isEqualTo(CostStatus.UNPRICED);
        assertThat(savedUnpriced.getCostAmount()).isNull();

        // Schedule batches (grouped by sourceService: INTERVIEW_SERVICE + RESUME_RAG_SERVICE = 2 batches)
        int createdBatches = schedulingService.createAndScheduleBatches();
        assertThat(createdBatches).isEqualTo(2);
        assertThat(batchRepository.count()).isEqualTo(2);

        // Process batches
        int processedBatches = schedulingService.processDueBatches();
        assertThat(processedBatches).isEqualTo(2);

        assertThat(ledgerRepository.count()).isEqualTo(3);
        AiCostLedgerEntry interviewLedger = ledgerRepository.findByUsageId(usageId1).orElseThrow();
        assertThat(interviewLedger.getTotalCost()).isEqualByComparingTo(new BigDecimal("0.00320000"));
        assertThat(interviewLedger.getLedgerStatus()).isEqualTo("POSTED");

        AiCostLedgerEntry unpricedLedger = ledgerRepository.findByUsageId(usageIdUnpriced).orElseThrow();
        assertThat(unpricedLedger.getLedgerStatus()).isEqualTo("UNPRICED");
        assertThat(unpricedLedger.getTotalCost()).isNull();

        // Re-running batch processing or reconciliation must NEVER create duplicate ledger entries
        int reprocessed = schedulingService.processDueBatches();
        assertThat(reprocessed).isZero();
        assertThat(ledgerRepository.count()).isEqualTo(3);

        // Verify Auth-Service usage sync outbox delivery & failure retry
        List<OutboxEvent> queuedSyncs = outboxRepository.findAll();
        assertThat(queuedSyncs).hasSize(2);
        doThrow(new RuntimeException("Auth unreachable")).when(authClient).syncUsage(any());
        assertThat(outboxService.deliverPendingBatch()).isZero();
        queuedSyncs = outboxRepository.findAll();
        assertThat(queuedSyncs).allMatch(e -> e.getAttempts() == 1 && e.getStatus() == OutboxStatus.PENDING);

        for (OutboxEvent e : queuedSyncs) {
            e.setNextAttemptAt(Instant.now().minusSeconds(1));
        }
        outboxRepository.saveAll(queuedSyncs);

        reset(authClient);
        doNothing().when(authClient).syncUsage(any());
        assertThat(outboxService.deliverPendingBatch()).isEqualTo(2);
        assertThat(outboxRepository.findAll()).allMatch(e -> e.getStatus() == OutboxStatus.DELIVERED);

        int aggCount = usageService.aggregateDailyUsage(LocalDate.ofInstant(ts, ZoneOffset.UTC));
        assertThat(aggCount).isGreaterThanOrEqualTo(2);
    }

    @Test
    void validatesIncomingCalculatedCostAndRejectsTamperedTotals() {
        UUID userId = UUID.randomUUID();
        Instant ts = Instant.now();

        IngestUsageRequest tampered = new IngestUsageRequest(
                "res-" + UUID.randomUUID(), userId, "RESUME_RAG_SERVICE", "RESUME_RAG", "RAG_QA",
                "req-bad", null, null, null, null, null, "res-1",
                "GROQ", "qwen/qwen3.8-27b",
                1000L, 500L, 0L, 0L, 1500L, null,
                new BigDecimal("0.10000000"), new BigDecimal("0.20000000"),
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("0.99000000"),
                "USD", "v1-2026-12", "CALCULATED", ts, 100L, "PROVIDER_USAGE",
                true, ts);

        assertThatThrownBy(() -> schedulingService.ingestSingle(tampered))
                .isInstanceOf(PaymentException.class)
                .extracting(e -> ((PaymentException) e).getErrorCode())
                .isEqualTo("INVALID_COST_TOTAL");

        IngestUsageRequest badSource = new IngestUsageRequest(
                "res-" + UUID.randomUUID(), userId, "UNKNOWN_SERVICE", "RESUME_RAG", "RAG_QA",
                "req-bad", null, null, null, null, null, "res-1",
                "GROQ", "qwen/qwen3.8-27b",
                1000L, 500L, 0L, 0L, 1500L, null,
                new BigDecimal("0.00020000"), new BigDecimal("0.00030000"),
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("0.00050000"),
                "USD", "v1-2026-12", "CALCULATED", ts, 100L, "PROVIDER_USAGE",
                true, ts);

        assertThatThrownBy(() -> schedulingService.ingestSingle(badSource))
                .isInstanceOf(PaymentException.class)
                .extracting(e -> ((PaymentException) e).getErrorCode())
                .isEqualTo("INVALID_SOURCE_SERVICE");
    }

    @Test
    void concurrentBatchWorkersAndStaleLeaseRecoveryRemainIdempotent() throws Exception {
        UUID userId = UUID.randomUUID();
        Instant ts = Instant.now();

        for (int i = 0; i < 6; i++) {
            schedulingService.ingestSingle(new IngestUsageRequest(
                    "int-conc-" + i + "-" + UUID.randomUUID(), userId, "INTERVIEW_SERVICE",
                    "AI_INTERVIEW", "PRIMARY_QUESTION_GENERATION",
                    "req-" + i, "sess-c", "sess-c", null, null, null, null,
                    "GROQ", "qwen/qwen3.8-27b",
                    1000L, 200L, 0L, 0L, 1200L, null,
                    new BigDecimal("0.00020000"), new BigDecimal("0.00012000"),
                    BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("0.00032000"),
                    "USD", "v1-2026-12", "CALCULATED", ts, 150L, "PROVIDER_USAGE",
                    true, ts));
        }

        assertThat(schedulingService.createAndScheduleBatches()).isEqualTo(1);

        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Callable<Integer>> workers = List.of(
                () -> schedulingService.processDueBatches(),
                () -> schedulingService.processDueBatches(),
                () -> schedulingService.processDueBatches(),
                () -> schedulingService.processDueBatches()
        );
        List<Future<Integer>> results = pool.invokeAll(workers);
        int totalProcessedBatches = 0;
        for (Future<Integer> f : results) {
            totalProcessedBatches += f.get();
        }
        pool.shutdown();

        assertThat(totalProcessedBatches).isEqualTo(1);
        assertThat(ledgerRepository.count()).isEqualTo(6);

        // Simulate expired lease recovery
        UsageBatch stuck = UsageBatch.builder()
                .batchId("batch-stale-" + UUID.randomUUID())
                .sourceService("INTERVIEW_SERVICE")
                .status(UsageBatchStatus.PROCESSING)
                .recordCount(0)
                .attempts(1)
                .maxAttempts(5)
                .scheduledAt(ts.minusSeconds(300))
                .nextAttemptAt(ts.minusSeconds(300))
                .lockedBy("dead-worker")
                .leaseUntil(ts.minusSeconds(10))
                .build();
        batchRepository.save(stuck);

        assertThat(schedulingService.reconcileUsageAndBatches()).isGreaterThanOrEqualTo(1);
        UsageBatch recovered = batchRepository.findByBatchId(stuck.getBatchId()).orElseThrow();
        assertThat(recovered.getStatus()).isEqualTo(UsageBatchStatus.RETRY_PENDING);
        assertThat(recovered.getLockedBy()).isNull();
    }
}
