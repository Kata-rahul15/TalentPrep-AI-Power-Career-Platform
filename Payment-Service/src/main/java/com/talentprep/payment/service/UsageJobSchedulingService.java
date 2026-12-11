package com.talentprep.payment.service;

import com.talentprep.payment.config.JobsProperties;
import com.talentprep.payment.dto.internal.BatchUsageRequest;
import com.talentprep.payment.dto.internal.EntitlementSnapshotResponse;
import com.talentprep.payment.dto.internal.IngestUsageRequest;
import com.talentprep.payment.dto.internal.UsageIngestionResponse;
import com.talentprep.payment.dto.internal.UsageSyncOutboxPayload;
import com.talentprep.payment.entity.AiCostLedgerEntry;
import com.talentprep.payment.entity.AiUsageRecord;
import com.talentprep.payment.entity.UsageBatch;
import com.talentprep.payment.entity.UsageBatchItem;
import com.talentprep.payment.entity.enums.CostStatus;
import com.talentprep.payment.entity.enums.UsageBatchItemStatus;
import com.talentprep.payment.entity.enums.UsageBatchStatus;
import com.talentprep.payment.exception.PaymentException;
import com.talentprep.payment.repository.AiCostLedgerRepository;
import com.talentprep.payment.repository.AiUsageRecordRepository;
import com.talentprep.payment.repository.UsageBatchItemRepository;
import com.talentprep.payment.repository.UsageBatchRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Business service inside Payment-Service responsible for durable usage persistence,
 * usage batch creation, scheduling, idempotent batch processing, ledger accounting,
 * reconciliation, and Auth-Service usage sync outbox queueing.
 *
 * AI provider token cost calculation is strictly owned by Resume-RAG-Service and Interview-Service;
 * this service validates and accounts for the received values.
 */
@Service
public class UsageJobSchedulingService {

    private static final Logger log = LoggerFactory.getLogger(UsageJobSchedulingService.class);
    private static final BigDecimal COST_TOLERANCE = new BigDecimal("0.00010000");

    private final AiUsageRecordRepository usageRepository;
    private final UsageBatchRepository batchRepository;
    private final UsageBatchItemRepository batchItemRepository;
    private final AiCostLedgerRepository ledgerRepository;
    private final OutboxService outboxService;
    private final SubscriptionService subscriptionService;
    private final JobsProperties jobsProperties;
    private final TransactionTemplate transactionTemplate;

    public UsageJobSchedulingService(
            AiUsageRecordRepository usageRepository,
            UsageBatchRepository batchRepository,
            UsageBatchItemRepository batchItemRepository,
            AiCostLedgerRepository ledgerRepository,
            OutboxService outboxService,
            SubscriptionService subscriptionService,
            JobsProperties jobsProperties,
            PlatformTransactionManager transactionManager) {
        this.usageRepository = usageRepository;
        this.batchRepository = batchRepository;
        this.batchItemRepository = batchItemRepository;
        this.ledgerRepository = ledgerRepository;
        this.outboxService = outboxService;
        this.subscriptionService = subscriptionService;
        this.jobsProperties = jobsProperties;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Transactional
    public UsageIngestionResponse ingestSingle(IngestUsageRequest req) {
        validateIncomingUsage(req);
        String usageId = req.usageId().trim();
        if (usageRepository.existsByUsageId(usageId)) {
            return new UsageIngestionResponse(0, 1);
        }

        CostStatus costStatus = resolveIncomingCostStatus(req);
        String calcStatus = req.calculationStatus() != null && !req.calculationStatus().isBlank()
                ? req.calculationStatus().trim().toUpperCase()
                : costStatus.name();
        long otherTokens = req.otherTokens() != null ? req.otherTokens() : 0L;
        long totalTokens = req.totalTokens() != null && req.totalTokens() > 0
                ? req.totalTokens()
                : (req.inputTokens() + req.outputTokens() + otherTokens);

        AiUsageRecord record = AiUsageRecord.builder()
                .usageId(usageId)
                .userId(req.userId())
                .sourceService(req.sourceService().trim().toUpperCase())
                .featureName(req.featureName().trim().toUpperCase())
                .operationName(req.operationName().trim().toUpperCase())
                .requestId(req.requestId())
                .sessionId(req.sessionId())
                .interviewId(req.interviewId())
                .answerId(req.answerId())
                .questionId(req.questionId())
                .evaluationTaskId(req.evaluationTaskId())
                .resumeId(req.resumeId())
                .provider(req.provider().trim().toUpperCase())
                .model(req.model().trim())
                .inputTokens(req.inputTokens())
                .outputTokens(req.outputTokens())
                .cachedInputTokens(req.cachedInputTokens())
                .otherTokens(otherTokens)
                .totalTokens(totalTokens)
                .tokenBreakdown(req.tokenBreakdown())
                .inputCost(scale8(req.inputCost()))
                .outputCost(scale8(req.outputCost()))
                .cachedInputCost(scale8(req.cachedInputCost()))
                .otherCost(scale8(req.otherCost()))
                .costAmount(scale8(req.totalCost()))
                .costCurrency(req.currency() != null && !req.currency().isBlank() ? req.currency().trim().toUpperCase() : null)
                .pricingVersion(req.pricingVersion())
                .costStatus(costStatus)
                .calculationStatus(calcStatus)
                .calculationTimestamp(req.calculationTimestamp())
                .requestDurationMs(req.requestDurationMs())
                .metadataSource(req.metadataSource())
                .callSucceeded(req.callSucceeded())
                .batchStatus(UsageBatchStatus.RECEIVED)
                .ledgerPosted(false)
                .usageTimestamp(req.usageTimestamp())
                .build();

        try {
            usageRepository.saveAndFlush(record);
            log.info("[USAGE_PERSISTENCE] usageId={} sourceService={} userId={} provider={} model={} totalCost={} currency={} status=PERSISTED",
                    usageId, record.getSourceService(), record.getUserId(), record.getProvider(),
                    record.getModel(), record.getCostAmount(), record.getCostCurrency());
            return new UsageIngestionResponse(1, 0);
        } catch (DataIntegrityViolationException duplicate) {
            return new UsageIngestionResponse(0, 1);
        }
    }

    @Transactional
    public UsageIngestionResponse ingestBatch(BatchUsageRequest batch) {
        int accepted = 0;
        int duplicates = 0;
        for (IngestUsageRequest req : batch.records()) {
            UsageIngestionResponse single = ingestSingle(req);
            accepted += single.acceptedCount();
            duplicates += single.duplicateCount();
        }
        return new UsageIngestionResponse(accepted, duplicates);
    }

    @Transactional
    public int createAndScheduleBatches() {
        int batchSize = Math.max(1, jobsProperties.getUsageBatchSize());
        List<AiUsageRecord> unbatched = usageRepository.findUnbatchedForUpdate(PageRequest.of(0, batchSize));
        if (unbatched.isEmpty()) {
            return 0;
        }

        Map<String, List<AiUsageRecord>> bySource = unbatched.stream()
                .collect(Collectors.groupingBy(AiUsageRecord::getSourceService, LinkedHashMap::new, Collectors.toList()));

        Instant now = Instant.now();
        int createdBatches = 0;
        for (Map.Entry<String, List<AiUsageRecord>> entry : bySource.entrySet()) {
            String sourceService = entry.getKey();
            List<AiUsageRecord> records = entry.getValue();
            String batchId = "batch-" + UUID.randomUUID();

            UsageBatch batch = UsageBatch.builder()
                    .batchId(batchId)
                    .sourceService(sourceService)
                    .status(UsageBatchStatus.SCHEDULED)
                    .recordCount(records.size())
                    .successfulRecords(0)
                    .failedRecords(0)
                    .attempts(0)
                    .maxAttempts(Math.max(1, jobsProperties.getUsageBatchMaxAttempts()))
                    .scheduledAt(now)
                    .nextAttemptAt(now)
                    .build();
            batchRepository.save(batch);

            List<UsageBatchItem> items = new ArrayList<>(records.size());
            for (AiUsageRecord record : records) {
                if (batchItemRepository.existsByUsageId(record.getUsageId())) {
                    continue;
                }
                items.add(UsageBatchItem.builder()
                        .batchId(batchId)
                        .usageId(record.getUsageId())
                        .processingStatus(UsageBatchItemStatus.PENDING)
                        .build());
                record.setBatchId(batchId);
                record.setBatchStatus(UsageBatchStatus.SCHEDULED);
            }
            if (items.isEmpty()) {
                batch.setStatus(UsageBatchStatus.COMPLETED);
                batch.setCompletedAt(now);
                batchRepository.save(batch);
                continue;
            }
            batch.setRecordCount(items.size());
            batchRepository.save(batch);
            batchItemRepository.saveAll(items);
            usageRepository.saveAll(records);

            log.info("[USAGE_BATCH_CREATED] batchId={} sourceService={} recordCount={} scheduledAt={}",
                    batchId, sourceService, items.size(), now);
            createdBatches++;
        }
        return createdBatches;
    }

    public int processDueBatches() {
        reconcileStaleProcessingBatches();

        int concurrency = Math.max(1, jobsProperties.getUsageBatchConcurrency());
        List<UsageBatch> due = transactionTemplate.execute(status ->
                batchRepository.findDueBatches(Instant.now(), PageRequest.of(0, concurrency)));
        if (due == null || due.isEmpty()) {
            return 0;
        }

        int processedBatches = 0;
        for (UsageBatch candidate : due) {
            if (!tryClaimBatch(candidate.getId())) {
                continue;
            }
            try {
                executeClaimedBatch(candidate.getId());
                processedBatches++;
            } catch (Exception ex) {
                markBatchFailure(candidate.getId(), ex);
            }
        }
        return processedBatches;
    }

    protected boolean tryClaimBatch(UUID batchRowId) {
        return Boolean.TRUE.equals(transactionTemplate.execute(status -> {
            Optional<UsageBatch> opt = batchRepository.findByIdForUpdate(batchRowId);
            if (opt.isEmpty()) return false;
            UsageBatch batch = opt.get();
            Instant now = Instant.now();
            if (batch.getStatus() != UsageBatchStatus.SCHEDULED
                    && batch.getStatus() != UsageBatchStatus.RETRY_PENDING) {
                return false;
            }
            if (batch.getNextAttemptAt() != null && batch.getNextAttemptAt().isAfter(now)) {
                return false;
            }
            batch.setStatus(UsageBatchStatus.PROCESSING);
            batch.setLockedBy(jobsProperties.getInstanceId());
            batch.setLeaseUntil(now.plusSeconds(Math.max(30, jobsProperties.getLockLeaseSeconds())));
            batch.setStartedAt(now);
            batch.setAttempts(batch.getAttempts() + 1);
            batch.setLastError(null);
            batchRepository.save(batch);
            return true;
        }));
    }

    protected void executeClaimedBatch(UUID batchRowId) {
        long startedNanos = System.nanoTime();
        transactionTemplate.executeWithoutResult(status -> {
            UsageBatch batch = batchRepository.findById(batchRowId)
                    .orElseThrow(() -> new IllegalStateException("Batch not found: " + batchRowId));

            List<UsageBatchItem> items = batchItemRepository.findAllByBatchIdOrderByCreatedAtAsc(batch.getBatchId());
            List<String> usageIds = items.stream().map(UsageBatchItem::getUsageId).toList();
            Map<String, AiUsageRecord> recordsByUsageId = usageRepository.findAllByUsageIdIn(usageIds).stream()
                    .collect(Collectors.toMap(AiUsageRecord::getUsageId, r -> r));

            int successCount = 0;
            int failCount = 0;
            Map<UUID, UserBatchDelta> userDeltas = new LinkedHashMap<>();

            for (UsageBatchItem item : items) {
                if (item.getProcessingStatus() == UsageBatchItemStatus.PROCESSED) {
                    successCount++;
                    continue;
                }
                AiUsageRecord record = recordsByUsageId.get(item.getUsageId());
                if (record == null) {
                    failCount++;
                    item.setProcessingStatus(UsageBatchItemStatus.FAILED);
                    item.setErrorMessage("Usage record missing for usageId=" + item.getUsageId());
                    batchItemRepository.save(item);
                    continue;
                }

                boolean newlyPosted = postLedgerIdempotently(batch.getBatchId(), record);
                record.setLedgerPosted(true);
                record.setBatchStatus(UsageBatchStatus.COMPLETED);
                usageRepository.save(record);

                item.setProcessingStatus(UsageBatchItemStatus.PROCESSED);
                item.setProcessedAt(Instant.now());
                item.setErrorMessage(null);
                batchItemRepository.save(item);
                successCount++;

                if (newlyPosted) {
                    UserBatchDelta delta = userDeltas.computeIfAbsent(record.getUserId(), k -> new UserBatchDelta());
                    delta.requests += 1;
                    delta.inputTokens += record.getInputTokens() != null ? record.getInputTokens() : 0L;
                    delta.outputTokens += record.getOutputTokens() != null ? record.getOutputTokens() : 0L;
                    delta.cachedTokens += record.getCachedInputTokens() != null ? record.getCachedInputTokens() : 0L;
                    if (record.getCostAmount() != null) {
                        delta.costUsd = delta.costUsd.add(record.getCostAmount());
                    }
                    if (record.getCostCurrency() != null) {
                        delta.currency = record.getCostCurrency();
                    }
                }
            }

            // Enqueue retry-safe Auth-Service usage sync events (no network call inside DB transaction)
            for (Map.Entry<UUID, UserBatchDelta> entry : userDeltas.entrySet()) {
                UUID userId = entry.getKey();
                UserBatchDelta delta = entry.getValue();
                EntitlementSnapshotResponse ent = subscriptionService.getEffectiveEntitlement(userId);
                String eventId = "usage-sync-" + batch.getBatchId() + "-" + userId;
                outboxService.enqueueUsageSyncEvent(new UsageSyncOutboxPayload(
                        eventId,
                        batch.getBatchId(),
                        userId,
                        ent.planCode().name(),
                        delta.requests,
                        delta.inputTokens,
                        delta.outputTokens,
                        delta.cachedTokens,
                        delta.costUsd.setScale(8, RoundingMode.HALF_UP),
                        delta.currency,
                        ent.effectiveAt(),
                        ent.expiresAt(),
                        System.currentTimeMillis()
                ));
            }

            long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
            batch.setSuccessfulRecords(successCount);
            batch.setFailedRecords(failCount);
            batch.setDurationMs(durationMs);
            batch.setLockedBy(null);
            batch.setLeaseUntil(null);

            if (failCount == 0) {
                batch.setStatus(UsageBatchStatus.COMPLETED);
                batch.setCompletedAt(Instant.now());
            } else if (batch.getAttempts() >= batch.getMaxAttempts()) {
                batch.setStatus(UsageBatchStatus.FAILED);
                batch.setCompletedAt(Instant.now());
                batch.setLastError(failCount + " batch items failed permanently.");
            } else {
                long delaySec = computeBackoffSeconds(batch.getAttempts());
                batch.setStatus(UsageBatchStatus.RETRY_PENDING);
                batch.setNextAttemptAt(Instant.now().plusSeconds(delaySec));
                batch.setLastError(failCount + " batch items failed; retry scheduled.");
            }
            batchRepository.save(batch);

            log.info("[USAGE_BATCH_EXECUTED] batchId={} recordCount={} successfulRecords={} failedRecords={} retryCount={} durationMs={} finalStatus={}",
                    batch.getBatchId(), batch.getRecordCount(), successCount, failCount,
                    batch.getAttempts(), durationMs, batch.getStatus());
        });
    }

    protected void markBatchFailure(UUID batchRowId, Exception ex) {
        transactionTemplate.executeWithoutResult(status -> batchRepository.findById(batchRowId).ifPresent(batch -> {
            batch.setLockedBy(null);
            batch.setLeaseUntil(null);
            batch.setLastError(ex.getMessage());
            if (batch.getAttempts() >= batch.getMaxAttempts()) {
                batch.setStatus(UsageBatchStatus.FAILED);
                batch.setCompletedAt(Instant.now());
                log.error("[USAGE_BATCH_EXECUTED] service=PAYMENT_SERVICE batchId={} stage=BATCH_PROCESSING exception={} retryCount={} finalStatus=FAILED error={}",
                        batch.getBatchId(), ex.getClass().getSimpleName(), batch.getAttempts(), ex.getMessage(), ex);
            } else {
                long delaySec = computeBackoffSeconds(batch.getAttempts());
                Instant nextRetry = Instant.now().plusSeconds(delaySec);
                batch.setStatus(UsageBatchStatus.RETRY_PENDING);
                batch.setNextAttemptAt(nextRetry);
                log.error("[USAGE_BATCH_EXECUTED] service=PAYMENT_SERVICE batchId={} stage=BATCH_PROCESSING exception={} retryCount={} nextRetryAt={} finalStatus=RETRY_PENDING error={}",
                        batch.getBatchId(), ex.getClass().getSimpleName(), batch.getAttempts(), nextRetry, ex.getMessage());
            }
            batchRepository.save(batch);
        }));
    }

    @Transactional
    public int reconcileUsageAndBatches() {
        int recoveredLeases = reconcileStaleProcessingBatches();
        int scheduledBatches = createAndScheduleBatches();
        int deadLetterRequeued = outboxService.requeueDeadLetterEvents(jobsProperties.getOutboxBatchSize());
        long unpriced = usageRepository.countByCostStatusIn(List.of(CostStatus.UNPRICED, CostStatus.PRICING_MISSING));
        if (unpriced > 0) {
            log.warn("[USAGE_RECONCILIATION] Found {} UNPRICED/PRICING_MISSING usage records awaiting pricing reconciliation.", unpriced);
        }
        return recoveredLeases + scheduledBatches + deadLetterRequeued;
    }

    @Transactional
    public int reconcileStaleProcessingBatches() {
        List<UsageBatch> expired = batchRepository.findExpiredProcessingLeases(
                Instant.now(), PageRequest.of(0, 50));
        int count = 0;
        for (UsageBatch batch : expired) {
            batch.setLockedBy(null);
            batch.setLeaseUntil(null);
            if (batch.getAttempts() >= batch.getMaxAttempts()) {
                batch.setStatus(UsageBatchStatus.FAILED);
                batch.setCompletedAt(Instant.now());
                batch.setLastError("Batch lease expired after max retry attempts.");
            } else {
                batch.setStatus(UsageBatchStatus.RETRY_PENDING);
                batch.setNextAttemptAt(Instant.now());
                batch.setLastError("Recovered expired PROCESSING lease.");
            }
            batchRepository.save(batch);
            count++;
        }
        return count;
    }

    private boolean postLedgerIdempotently(String batchId, AiUsageRecord record) {
        if (ledgerRepository.existsByUsageId(record.getUsageId())) {
            return false;
        }
        String ledgerStatus = (record.getCostStatus() == CostStatus.CALCULATED || record.getCostStatus() == CostStatus.ESTIMATED)
                ? "POSTED"
                : "UNPRICED";
        long totalTokens = record.getTotalTokens() != null && record.getTotalTokens() > 0
                ? record.getTotalTokens()
                : (record.getInputTokens() + record.getOutputTokens() + (record.getOtherTokens() != null ? record.getOtherTokens() : 0L));

        AiCostLedgerEntry entry = AiCostLedgerEntry.builder()
                .usageId(record.getUsageId())
                .batchId(batchId)
                .userId(record.getUserId())
                .sourceService(record.getSourceService())
                .featureName(record.getFeatureName())
                .operationName(record.getOperationName())
                .provider(record.getProvider())
                .model(record.getModel())
                .inputTokens(record.getInputTokens())
                .outputTokens(record.getOutputTokens())
                .cachedInputTokens(record.getCachedInputTokens())
                .otherTokens(record.getOtherTokens() != null ? record.getOtherTokens() : 0L)
                .totalTokens(totalTokens)
                .inputCost(record.getInputCost())
                .outputCost(record.getOutputCost())
                .cachedInputCost(record.getCachedInputCost())
                .otherCost(record.getOtherCost())
                .totalCost(record.getCostAmount())
                .currency(record.getCostCurrency())
                .pricingVersion(record.getPricingVersion())
                .ledgerStatus(ledgerStatus)
                .usageTimestamp(record.getUsageTimestamp())
                .build();

        try {
            ledgerRepository.saveAndFlush(entry);
            return true;
        } catch (DataIntegrityViolationException duplicate) {
            return false;
        }
    }

    private void validateIncomingUsage(IngestUsageRequest req) {
        if (req == null || req.usageId() == null || req.usageId().isBlank()) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "INVALID_USAGE_ID", "usageId is required.");
        }
        if (req.userId() == null) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "INVALID_USER_ID", "userId is required.");
        }
        String source = req.sourceService() == null ? "" : req.sourceService().trim().toUpperCase();
        List<String> allowed = jobsProperties.getAllowedUsageSources();
        if (source.isBlank() || (allowed != null && !allowed.isEmpty()
                && allowed.stream().noneMatch(s -> s.equalsIgnoreCase(source)))) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "INVALID_SOURCE_SERVICE",
                    "Unsupported sourceService: " + req.sourceService());
        }
        if (req.inputTokens() < 0 || req.outputTokens() < 0 || req.cachedInputTokens() < 0
                || (req.otherTokens() != null && req.otherTokens() < 0)
                || (req.totalTokens() != null && req.totalTokens() < 0)) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "INVALID_TOKEN_COUNTS", "Token counts must be non-negative.");
        }
        validateNonNegativeCost(req.inputCost(), "inputCost");
        validateNonNegativeCost(req.outputCost(), "outputCost");
        validateNonNegativeCost(req.cachedInputCost(), "cachedInputCost");
        validateNonNegativeCost(req.otherCost(), "otherCost");
        validateNonNegativeCost(req.totalCost(), "totalCost");

        if ("PENDING".equalsIgnoreCase(req.calculationStatus())) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "INVALID_CALCULATION_STATUS",
                    "Usage records with calculationStatus=PENDING cannot be ingested into Payment-Service.");
        }
        if ("FAILED".equalsIgnoreCase(req.calculationStatus())) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "INVALID_CALCULATION_STATUS",
                    "Failed cost calculation records cannot be ingested into Payment-Service.");
        }

        boolean isCalculated = "CALCULATED".equalsIgnoreCase(req.calculationStatus())
                || (req.calculationStatus() == null && req.totalCost() != null);
        if (isCalculated) {
            if (req.totalCost() == null) {
                throw new PaymentException(HttpStatus.BAD_REQUEST, "MISSING_TOTAL_COST",
                        "totalCost is required for calculated usage records.");
            }
            if (req.currency() == null || req.currency().isBlank()) {
                throw new PaymentException(HttpStatus.BAD_REQUEST, "MISSING_CURRENCY",
                        "currency is required for calculated usage records.");
            }
            if (req.pricingVersion() == null || req.pricingVersion().isBlank()) {
                throw new PaymentException(HttpStatus.BAD_REQUEST, "MISSING_PRICING_VERSION",
                        "pricingVersion is required for calculated usage records.");
            }
            boolean anyComponentPresent = req.inputCost() != null || req.outputCost() != null
                    || req.cachedInputCost() != null || req.otherCost() != null;
            if (anyComponentPresent) {
                BigDecimal expectedSum = (req.inputCost() != null ? req.inputCost() : BigDecimal.ZERO)
                        .add(req.outputCost() != null ? req.outputCost() : BigDecimal.ZERO)
                        .add(req.cachedInputCost() != null ? req.cachedInputCost() : BigDecimal.ZERO)
                        .add(req.otherCost() != null ? req.otherCost() : BigDecimal.ZERO);
                if (expectedSum.subtract(req.totalCost()).abs().compareTo(COST_TOLERANCE) > 0) {
                    throw new PaymentException(HttpStatus.BAD_REQUEST, "INVALID_COST_TOTAL",
                            "totalCost does not match sum of component costs.");
                }
            }
        }
    }

    private void validateNonNegativeCost(BigDecimal value, String field) {
        if (value != null && value.compareTo(BigDecimal.ZERO) < 0) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "NEGATIVE_COST", field + " cannot be negative.");
        }
    }

    private CostStatus resolveIncomingCostStatus(IngestUsageRequest req) {
        if ("METADATA_UNAVAILABLE".equalsIgnoreCase(req.metadataSource())
                || "METADATA_UNAVAILABLE".equalsIgnoreCase(req.calculationStatus())) {
            return CostStatus.METADATA_UNAVAILABLE;
        }
        if ("UNPRICED".equalsIgnoreCase(req.calculationStatus())
                || "PRICING_MISSING".equalsIgnoreCase(req.calculationStatus())) {
            return CostStatus.UNPRICED;
        }
        if (req.totalCost() != null) {
            return CostStatus.CALCULATED;
        }
        return CostStatus.UNPRICED;
    }

    private BigDecimal scale8(BigDecimal val) {
        return val != null ? val.setScale(8, RoundingMode.HALF_UP) : null;
    }

    private long computeBackoffSeconds(int attempt) {
        long base = Math.max(1L, jobsProperties.getUsageBatchRetryBaseSeconds());
        long max = Math.max(base, jobsProperties.getUsageBatchRetryMaxSeconds());
        long exp = base * (1L << Math.min(10, Math.max(0, attempt - 1)));
        return Math.min(max, exp);
    }

    private static final class UserBatchDelta {
        long requests = 0;
        long inputTokens = 0;
        long outputTokens = 0;
        long cachedTokens = 0;
        BigDecimal costUsd = BigDecimal.ZERO;
        String currency = "USD";
    }
}
