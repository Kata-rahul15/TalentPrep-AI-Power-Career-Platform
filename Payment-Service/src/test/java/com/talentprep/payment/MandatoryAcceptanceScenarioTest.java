package com.talentprep.payment;

import com.talentprep.payment.client.AuthServiceInternalClient;
import com.talentprep.payment.dto.internal.*;
import com.talentprep.payment.entity.OutboxEvent;
import com.talentprep.payment.entity.enums.FeatureKey;
import com.talentprep.payment.entity.enums.OutboxStatus;
import com.talentprep.payment.entity.enums.PlanCode;
import com.talentprep.payment.entity.enums.QuotaReservationStatus;
import com.talentprep.payment.exception.PaymentException;
import com.talentprep.payment.repository.AiCostLedgerRepository;
import com.talentprep.payment.repository.AiUsageRecordRepository;
import com.talentprep.payment.repository.OutboxEventRepository;
import com.talentprep.payment.service.OutboxService;
import com.talentprep.payment.service.QuotaService;
import com.talentprep.payment.service.SubscriptionService;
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
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Verifies the Mandatory Acceptance Scenario end-to-end:
 * 1. Free user starts with 3 resume analyses available.
 * 2. Atomic reservation is obtained before analysis.
 * 3. Completion consumes reservation immediately (remaining becomes 2) without waiting for AI cost calculation or 20s batch.
 * 4. PENDING cost records are rejected if pushed prematurely.
 * 5. Single calculated cost record (batch size 1 < 50) is ingested, batched, posted to ledger, and queued for Auth sync.
 * 6. Auth sync failure retries independently without duplicating ledger entries or mutating consumed quota.
 */
@SpringBootTest
@ActiveProfiles("test")
class MandatoryAcceptanceScenarioTest {

    @Autowired private SubscriptionService subscriptionService;
    @Autowired private QuotaService quotaService;
    @Autowired private UsageIngestionService usageIngestionService;
    @Autowired private UsageJobSchedulingService schedulingService;
    @Autowired private OutboxService outboxService;
    @Autowired private OutboxEventRepository outboxRepository;
    @Autowired private AiUsageRecordRepository usageRecordRepository;
    @Autowired private AiCostLedgerRepository ledgerRepository;

    @MockitoBean private AuthServiceInternalClient authClient;

    @BeforeEach
    void cleanTables() {
        outboxRepository.deleteAll();
        ledgerRepository.deleteAll();
        usageRecordRepository.deleteAll();
    }

    @Test
    void singleRecordBatchAndImmediateQuotaUpdateEndToEnd() {
        UUID userId = UUID.randomUUID();
        UUID resumeId = UUID.randomUUID();

        // 1. Free user starts with 3 resume analyses available
        EntitlementSnapshotResponse initialEnt = subscriptionService.getEffectiveEntitlement(userId);
        assertThat(initialEnt.planCode()).isEqualTo(PlanCode.FREE);
        assertThat(initialEnt.quotas()).anySatisfy(q -> {
            assertThat(q.featureKey()).isEqualTo(FeatureKey.RESUME_UPLOAD);
            assertThat(q.limit()).isEqualTo(3);
            assertThat(q.remaining()).isEqualTo(3);
        });

        // 2. Obtain atomic quota reservation before starting resume analysis
        QuotaReservationResponse reserved = quotaService.reserveQuota(new ReserveQuotaRequest(
                userId, FeatureKey.RESUME_UPLOAD, "resume-upload-" + resumeId, resumeId.toString()));
        assertThat(reserved.status()).isEqualTo(QuotaReservationStatus.RESERVED);
        assertThat(reserved.remaining()).isEqualTo(2);

        // 3. Consume reservation immediately upon durable completion -> remaining stays 2 (consumed=1) BEFORE any AI cost batch
        QuotaReservationResponse consumed = quotaService.consumeQuota(new FinalizeQuotaRequest(
                reserved.reservationId(), resumeId.toString(), null));
        assertThat(consumed.status()).isEqualTo(QuotaReservationStatus.CONSUMED);
        assertThat(consumed.consumed()).isEqualTo(1);
        assertThat(consumed.reserved()).isZero();
        assertThat(consumed.remaining()).isEqualTo(2);
        assertThat(usageRecordRepository.count()).isZero();

        // Quota consumption immediately enqueued durable Auth projection sync
        assertThat(outboxRepository.findAll()).hasSize(1);

        // 4. Verify PENDING calculation status is NEVER accepted into Payment-Service cost accounting
        Instant ts = Instant.now();
        IngestUsageRequest pendingCostRecord = new IngestUsageRequest(
                "res-pending-" + UUID.randomUUID(), userId, "RESUME_RAG_SERVICE",
                "RESUME_ANALYSIS", "ANALYZE_AND_ATS",
                "req-pending", null, null, null, null, null, resumeId.toString(),
                "GROQ", "openai/gpt-oss-120b",
                2000L, 500L, 0L, 0L, 2500L, null,
                null, null, null, null, null,
                null, null, "PENDING", null, 300L, "PROVIDER_USAGE",
                true, ts);
        assertThatThrownBy(() -> usageIngestionService.ingestSingle(pendingCostRecord))
                .isInstanceOf(PaymentException.class)
                .extracting(e -> ((PaymentException) e).getErrorCode())
                .isEqualTo("INVALID_CALCULATION_STATUS");

        // 5. Deliver single CALCULATED record (batch size = 1, well below max 50)
        String usageId = "res-calc-" + UUID.randomUUID();
        IngestUsageRequest calculatedRecord = new IngestUsageRequest(
                usageId, userId, "RESUME_RAG_SERVICE",
                "RESUME_ANALYSIS", "ANALYZE_AND_ATS",
                "req-1", null, null, null, null, null, resumeId.toString(),
                "GROQ", "openai/gpt-oss-120b",
                2000L, 500L, 0L, 0L, 2500L, null,
                new BigDecimal("0.00030000"), new BigDecimal("0.00030000"),
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("0.00060000"),
                "USD", "v1-2026-12", "CALCULATED", ts, 310L, "PROVIDER_USAGE",
                true, ts);

        UsageIngestionResponse ingested = usageIngestionService.ingestBatch(new BatchUsageRequest(List.of(calculatedRecord)));
        assertThat(ingested.acceptedCount()).isEqualTo(1);
        assertThat(ingested.duplicateCount()).isZero();

        // Single-record batch is scheduled & processed immediately
        assertThat(schedulingService.createAndScheduleBatches()).isEqualTo(1);
        assertThat(schedulingService.processDueBatches()).isEqualTo(1);
        assertThat(ledgerRepository.count()).isEqualTo(1);
        assertThat(ledgerRepository.findByUsageId(usageId)).isPresent();

        // Outbox now contains quota-consume sync + AI usage delta sync
        List<OutboxEvent> outboxEvents = outboxRepository.findAll();
        assertThat(outboxEvents).hasSize(2);

        // 6. Auth synchronization failure retries independently without duplicating cost records or mutating consumed quota
        doThrow(new RuntimeException("Auth-Service down")).when(authClient).syncUsage(any());
        assertThat(outboxService.deliverPendingBatch()).isZero();

        assertThat(ledgerRepository.count()).isEqualTo(1);
        EntitlementSnapshotResponse afterAuthFail = subscriptionService.getEffectiveEntitlement(userId);
        assertThat(afterAuthFail.quotas()).anySatisfy(q -> {
            if (q.featureKey() == FeatureKey.RESUME_UPLOAD) {
                assertThat(q.consumed()).isEqualTo(1);
                assertThat(q.remaining()).isEqualTo(2);
            }
        });

        // 7. Auth-Service recovers -> independent retry succeeds and delivers both projections
        List<OutboxEvent> pendingRetries = outboxRepository.findAll();
        pendingRetries.forEach(e -> e.setNextAttemptAt(Instant.now().minusSeconds(1)));
        outboxRepository.saveAll(pendingRetries);

        reset(authClient);
        doNothing().when(authClient).syncUsage(any());
        int delivered = outboxService.deliverPendingBatch();
        assertThat(delivered).isEqualTo(2);
        assertThat(outboxRepository.findAll()).allMatch(e -> e.getStatus() == OutboxStatus.DELIVERED);
        verify(authClient, times(2)).syncUsage(any());
        assertThat(ledgerRepository.count()).isEqualTo(1);
    }
}
