package com.talentprep.interview.billing;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class InterviewAiUsageOutboxService {

    private static final Logger log = LoggerFactory.getLogger(InterviewAiUsageOutboxService.class);
    private static final String SOURCE_SERVICE = "INTERVIEW_SERVICE";
    private static final long PROCESSING_LEASE_SECONDS = 120L;

    private final InterviewAiUsageOutboxRepository outboxRepository;
    private final InterviewPaymentClient paymentClient;
    private final InterviewBillingProperties properties;
    private AiCostCalculationService costCalculationService;
    private TransactionTemplate transactionTemplate;

    public InterviewAiUsageOutboxService(
            InterviewAiUsageOutboxRepository outboxRepository,
            InterviewPaymentClient paymentClient,
            InterviewBillingProperties properties) {
        this.outboxRepository = outboxRepository;
        this.paymentClient = paymentClient;
        this.properties = properties;
    }

    @Autowired(required = false)
    public void setCostCalculationService(AiCostCalculationService costCalculationService) {
        this.costCalculationService = costCalculationService;
    }

    @Autowired(required = false)
    public void setTransactionManager(PlatformTransactionManager transactionManager) {
        if (transactionManager != null) {
            this.transactionTemplate = new TransactionTemplate(transactionManager);
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordUsage(
            UUID userId,
            UUID sessionId,
            String operationName,
            String requestId,
            String provider,
            String model,
            long inputTokens,
            long outputTokens,
            long cachedInputTokens,
            boolean callSucceeded) {
        long total = Math.max(0L, inputTokens) + Math.max(0L, outputTokens);
        recordUsage(userId, sessionId, sessionId, null, null, null,
                "AI_INTERVIEW", operationName, requestId, provider, model,
                inputTokens, outputTokens, cachedInputTokens, 0L, total, null,
                null, callSucceeded ? "PROVIDER_USAGE" : "CALL_FAILED_NO_USAGE", callSucceeded);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public InterviewAiUsageOutbox recordUsage(
            UUID userId,
            UUID sessionId,
            UUID interviewId,
            UUID answerId,
            UUID questionId,
            UUID evaluationTaskId,
            String featureName,
            String operationName,
            String requestId,
            String provider,
            String model,
            long inputTokens,
            long outputTokens,
            long cachedInputTokens,
            long otherTokens,
            long totalTokens,
            String tokenBreakdown,
            Long requestDurationMs,
            String metadataSource,
            boolean callSucceeded) {
        if (!properties.isUsageReportingEnabled() || userId == null) {
            return null;
        }
        String usageId = "int-" + UUID.randomUUID();
        try {
            long safeInput = Math.max(0L, inputTokens);
            long safeOutput = Math.max(0L, outputTokens);
            long safeCached = Math.max(0L, Math.min(cachedInputTokens, safeInput));
            long safeOther = Math.max(0L, otherTokens);
            long safeTotal = totalTokens > 0 ? totalTokens : (safeInput + safeOutput + safeOther);
            UUID effectiveInterviewId = interviewId != null ? interviewId : sessionId;

            InterviewAiUsageOutbox entry = InterviewAiUsageOutbox.builder()
                    .usageId(usageId)
                    .sourceService(SOURCE_SERVICE)
                    .userId(userId)
                    .sessionId(sessionId != null ? sessionId.toString() : null)
                    .interviewId(effectiveInterviewId != null ? effectiveInterviewId.toString() : null)
                    .answerId(answerId != null ? answerId.toString() : null)
                    .questionId(questionId != null ? questionId.toString() : null)
                    .evaluationTaskId(evaluationTaskId != null ? evaluationTaskId.toString() : null)
                    .featureName(featureName != null ? featureName : "AI_INTERVIEW")
                    .operationName(operationName != null ? operationName : "LLM_CALL")
                    .requestId(requestId)
                    .provider(provider != null ? provider.trim().toUpperCase() : "GROQ")
                    .model(model != null && !model.isBlank() ? model.trim() : "unknown")
                    .inputTokens(safeInput)
                    .outputTokens(safeOutput)
                    .cachedInputTokens(safeCached)
                    .otherTokens(safeOther)
                    .totalTokens(safeTotal)
                    .tokenBreakdown(tokenBreakdown)
                    .requestDurationMs(requestDurationMs)
                    .metadataSource(metadataSource)
                    .callSucceeded(callSucceeded)
                    .usageTimestamp(Instant.now())
                    .calculationStatus("PENDING")
                    .status("PENDING")
                    .build();

            InterviewAiUsageOutbox saved = outboxRepository.save(entry);
            log.info("[AI_USAGE_OUTBOX] persisted usageId={} outboxId={} status={} calculationStatus={}",
                    saved.getUsageId(), saved.getId(), saved.getStatus(), saved.getCalculationStatus());

            if (costCalculationService != null) {
                UUID outboxId = saved.getId();
                if (TransactionSynchronizationManager.isSynchronizationActive()) {
                    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            costCalculationService.scheduleOutboxCostCalculation(outboxId);
                        }
                    });
                } else {
                    costCalculationService.scheduleOutboxCostCalculation(outboxId);
                }
            }
            return saved;
        } catch (Exception ex) {
            log.error("[AI_USAGE_OUTBOX] service={} requestId={} usageId={} stage=OUTBOX_PERSISTENCE exception={} message={}",
                    SOURCE_SERVICE, requestId, usageId, ex.getClass().getSimpleName(), ex.getMessage(), ex);
            return null;
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recoverOnStartup() {
        if (!properties.isUsageReportingEnabled()) {
            return;
        }
        try {
            int reconciled = reconcilePendingCalculations();
            int recoveredProcessing = recoverStuckProcessing(Instant.now());
            int recoveredFailed = recoverFailedRecords(50);
            if (reconciled > 0 || recoveredProcessing > 0 || recoveredFailed > 0) {
                log.info("[AI_USAGE_OUTBOX] startup_recovery service={} reconciledCalculations={} recoveredProcessing={} recoveredFailed={}",
                        SOURCE_SERVICE, reconciled, recoveredProcessing, recoveredFailed);
            }
            flushPendingUsage();
        } catch (Exception ex) {
            log.warn("[AI_USAGE_OUTBOX] startup_recovery_failed service={} error={}", SOURCE_SERVICE, ex.getMessage());
        }
    }

    @Scheduled(fixedDelayString = "${talentprep.billing.usage-flush-interval-ms:20000}")
    public int flushPendingUsage() {
        if (!properties.isUsageReportingEnabled()) {
            return 0;
        }
        reconcilePendingCalculations();
        recoverStuckProcessing(Instant.now().minusSeconds(PROCESSING_LEASE_SECONDS));

        if (properties.getInternalToken() == null || properties.getInternalToken().isBlank()) {
            log.warn("[AI_USAGE_DELIVERY] service={} stage=CONFIG_CHECK status=SKIPPED reason=PAYMENT_INTERNAL_SERVICE_TOKEN_MISSING",
                    SOURCE_SERVICE);
            return 0;
        }

        int batchSize = Math.max(1, properties.getUsageBatchSize());
        List<InterviewAiUsageOutbox> due = claimDueCalculatedBatch(batchSize);
        if (due.isEmpty()) {
            return 0;
        }

        List<Map<String, Object>> payload = due.stream().map(this::toPaymentPayload).toList();
        try {
            paymentClient.pushUsageBatch(payload);
            markDelivered(due);
            return due.size();
        } catch (Exception ex) {
            markDeliveryFailure(due, ex);
            return 0;
        }
    }

    protected List<InterviewAiUsageOutbox> claimDueCalculatedBatch(int batchSize) {
        return runInTx(() -> {
            Instant now = Instant.now();
            List<InterviewAiUsageOutbox> candidates = outboxRepository.findDuePending(now, PageRequest.of(0, batchSize));
            List<InterviewAiUsageOutbox> eligible = candidates.stream()
                    .filter(this::isEligibleForDelivery)
                    .toList();
            if (eligible.isEmpty()) {
                return List.of();
            }
            Instant leaseUntil = now.plusSeconds(PROCESSING_LEASE_SECONDS);
            for (InterviewAiUsageOutbox row : eligible) {
                row.setStatus("PROCESSING");
                row.setNextAttemptAt(leaseUntil);
            }
            outboxRepository.saveAll(eligible);
            return eligible;
        });
    }

    protected void markDelivered(List<InterviewAiUsageOutbox> batch) {
        runInTx(() -> {
            Instant now = Instant.now();
            for (InterviewAiUsageOutbox row : batch) {
                int attempts = row.getAttempts() + 1;
                row.setAttempts(attempts);
                row.setStatus("DELIVERED");
                row.setDeliveredAt(now);
                row.setLastError(null);
                log.info("[AI_USAGE_DELIVERY] usageId={} sourceService={} batchSize={} attemptCount={} totalCost={} currency={} status=DELIVERED",
                        row.getUsageId(), SOURCE_SERVICE, batch.size(), attempts, row.getTotalCost(), row.getCurrency());
            }
            outboxRepository.saveAll(batch);
            return null;
        });
    }

    protected void markDeliveryFailure(List<InterviewAiUsageOutbox> batch, Exception ex) {
        runInTx(() -> {
            int maxRetries = Math.max(1, properties.getUsageMaxRetries());
            long baseDelay = Math.max(1L, properties.getUsageRetryBaseDelaySeconds());
            long maxDelay = Math.max(baseDelay, properties.getUsageRetryMaxDelaySeconds());
            for (InterviewAiUsageOutbox row : batch) {
                int attempts = row.getAttempts() + 1;
                row.setAttempts(attempts);
                row.setLastError(ex.getMessage());
                if (attempts >= maxRetries) {
                    row.setStatus("FAILED");
                    row.setNextAttemptAt(Instant.now().plusSeconds(maxDelay));
                    log.error("[AI_USAGE_DELIVERY] service={} requestId={} usageId={} stage=PAYMENT_DELIVERY exception={} attempt={} status=FAILED message={}",
                            SOURCE_SERVICE, row.getRequestId(), row.getUsageId(),
                            ex.getClass().getSimpleName(), attempts, ex.getMessage());
                } else {
                    long expDelay = baseDelay * (1L << Math.min(10, attempts - 1));
                    Instant nextAttempt = Instant.now().plusSeconds(Math.min(maxDelay, expDelay));
                    row.setStatus("PENDING");
                    row.setNextAttemptAt(nextAttempt);
                    log.warn("[AI_USAGE_DELIVERY] usageId={} sourceService={} batchSize={} attemptCount={} nextRetryAt={} status=RETRY_SCHEDULED error={}",
                            row.getUsageId(), SOURCE_SERVICE, batch.size(), attempts, nextAttempt, ex.getMessage());
                }
            }
            outboxRepository.saveAll(batch);
            return null;
        });
    }

    private boolean isEligibleForDelivery(InterviewAiUsageOutbox row) {
        if (row == null) return false;
        boolean eligible = AiCostCalculationService.STATUS_CALCULATED.equals(row.getCalculationStatus())
                && row.getTotalCost() != null
                && row.getCurrency() != null && !row.getCurrency().isBlank()
                && row.getPricingVersion() != null && !row.getPricingVersion().isBlank();
        if (!eligible) {
            log.debug("[AI_USAGE_DELIVERY] skipping_ineligible usageId={} status={} calculationStatus={} totalCost={}",
                    row.getUsageId(), row.getStatus(), row.getCalculationStatus(), row.getTotalCost());
        }
        return eligible;
    }

    public int recoverStuckProcessing(Instant cutoff) {
        return runInTx(() -> {
            List<InterviewAiUsageOutbox> stuck = outboxRepository.findStuckProcessing(cutoff, PageRequest.of(0, 100));
            if (stuck.isEmpty()) return 0;
            Instant now = Instant.now();
            for (InterviewAiUsageOutbox row : stuck) {
                row.setStatus("PENDING");
                row.setNextAttemptAt(now);
            }
            outboxRepository.saveAll(stuck);
            log.warn("[AI_USAGE_OUTBOX] recovered_stuck_processing service={} count={}", SOURCE_SERVICE, stuck.size());
            return stuck.size();
        });
    }

    @Scheduled(fixedDelayString = "${talentprep.billing.usage-failed-recovery-interval-ms:300000}")
    public int recoverTerminalFailedScheduled() {
        if (!properties.isUsageReportingEnabled()) {
            return 0;
        }
        return recoverFailedRecords(50);
    }

    public int recoverFailedRecords(int limit) {
        return runInTx(() -> {
            List<InterviewAiUsageOutbox> failed = outboxRepository.findFailedRecords(PageRequest.of(0, Math.max(1, limit)));
            if (failed.isEmpty()) return 0;
            Instant now = Instant.now();
            int recovered = 0;
            for (InterviewAiUsageOutbox row : failed) {
                if (isEligibleForDelivery(row) && (row.getNextAttemptAt() == null || !row.getNextAttemptAt().isAfter(now))) {
                    row.setStatus("PENDING");
                    row.setAttempts(0);
                    row.setNextAttemptAt(now);
                    recovered++;
                }
            }
            if (recovered > 0) {
                outboxRepository.saveAll(failed);
                log.info("[AI_USAGE_OUTBOX] recovered_failed_records service={} count={}", SOURCE_SERVICE, recovered);
            }
            return recovered;
        });
    }

    public int reconcilePendingCalculations() {
        if (costCalculationService == null) return 0;
        return runInTx(() -> {
            List<InterviewAiUsageOutbox> pending = outboxRepository.findPendingCalculation(PageRequest.of(0, 100));
            int count = 0;
            for (InterviewAiUsageOutbox row : pending) {
                costCalculationService.calculateAndApply(row);
                count++;
            }
            if (!pending.isEmpty()) {
                outboxRepository.saveAll(pending);
            }
            return count;
        });
    }

    @Scheduled(fixedDelayString = "${talentprep.billing.usage-unpriced-reconcile-interval-ms:60000}")
    public int reconcileUnpricedRecords() {
        if (costCalculationService == null || !properties.isUsageReportingEnabled()) return 0;
        return runInTx(() -> {
            List<InterviewAiUsageOutbox> unpriced = outboxRepository.findReconcilableUnpriced(PageRequest.of(0, 100));
            int repriced = 0;
            for (InterviewAiUsageOutbox row : unpriced) {
                costCalculationService.calculateAndApply(row);
                if (AiCostCalculationService.STATUS_CALCULATED.equals(row.getCalculationStatus())) {
                    repriced++;
                }
            }
            if (!unpriced.isEmpty()) {
                outboxRepository.saveAll(unpriced);
            }
            return repriced;
        });
    }

    private <T> T runInTx(java.util.function.Supplier<T> work) {
        if (transactionTemplate != null) {
            return transactionTemplate.execute(status -> work.get());
        }
        return work.get();
    }

    private Map<String, Object> toPaymentPayload(InterviewAiUsageOutbox r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("usageId", r.getUsageId());
        m.put("userId", r.getUserId());
        m.put("sourceService", r.getSourceService());
        m.put("featureName", r.getFeatureName());
        m.put("operationName", r.getOperationName());
        m.put("requestId", r.getRequestId());
        m.put("sessionId", r.getSessionId());
        m.put("interviewId", r.getInterviewId());
        m.put("answerId", r.getAnswerId());
        m.put("questionId", r.getQuestionId());
        m.put("evaluationTaskId", r.getEvaluationTaskId());
        m.put("provider", r.getProvider());
        m.put("model", r.getModel());
        m.put("inputTokens", r.getInputTokens());
        m.put("outputTokens", r.getOutputTokens());
        m.put("cachedInputTokens", r.getCachedInputTokens());
        m.put("otherTokens", r.getOtherTokens());
        m.put("totalTokens", r.getTotalTokens());
        m.put("tokenBreakdown", r.getTokenBreakdown());
        m.put("inputCost", r.getInputCost());
        m.put("outputCost", r.getOutputCost());
        m.put("cachedInputCost", r.getCachedInputCost());
        m.put("otherCost", r.getOtherCost());
        m.put("totalCost", r.getTotalCost());
        m.put("currency", r.getCurrency());
        m.put("pricingVersion", r.getPricingVersion());
        m.put("calculationStatus", r.getCalculationStatus());
        m.put("calculationTimestamp", r.getCalculationTimestamp());
        m.put("requestDurationMs", r.getRequestDurationMs());
        m.put("metadataSource", r.getMetadataSource());
        m.put("callSucceeded", r.isCallSucceeded());
        m.put("usageTimestamp", r.getUsageTimestamp());
        return m;
    }
}
