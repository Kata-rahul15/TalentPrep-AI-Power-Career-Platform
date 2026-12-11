package com.talentprep.interview.billing;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Comparator;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;

/**
 * Internal business service owning AI provider token cost calculation for Interview-Service.
 */
@Service
public class AiCostCalculationService {

    private static final Logger log = LoggerFactory.getLogger(AiCostCalculationService.class);
    private static final BigDecimal ONE_MILLION = new BigDecimal("1000000");

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_CALCULATED = "CALCULATED";
    public static final String STATUS_UNPRICED = "UNPRICED";
    public static final String STATUS_METADATA_UNAVAILABLE = "METADATA_UNAVAILABLE";
    public static final String STATUS_FAILED = "FAILED";

    public record CostCalculationResult(
            BigDecimal inputCost,
            BigDecimal outputCost,
            BigDecimal cachedInputCost,
            BigDecimal otherCost,
            BigDecimal totalCost,
            String currency,
            String pricingVersion,
            String calculationStatus,
            Instant calculationTimestamp
    ) {}

    private final InterviewAiPricingProperties pricingProperties;
    private final InterviewAiUsageOutboxRepository outboxRepository;
    private final InterviewBillingProperties billingProperties;
    private Executor usageCalculationExecutor;

    public AiCostCalculationService(
            InterviewAiPricingProperties pricingProperties,
            InterviewAiUsageOutboxRepository outboxRepository,
            InterviewBillingProperties billingProperties) {
        this.pricingProperties = pricingProperties;
        this.outboxRepository = outboxRepository;
        this.billingProperties = billingProperties;
    }

    @Autowired(required = false)
    public void setUsageCalculationExecutor(
            @Qualifier("usageCalculationExecutor") Executor usageCalculationExecutor) {
        this.usageCalculationExecutor = usageCalculationExecutor;
    }

    public CostCalculationResult calculateCost(
            String provider,
            String model,
            long inputTokens,
            long outputTokens,
            long cachedInputTokens,
            long otherTokens,
            String metadataSource,
            Instant usageTimestamp) {

        long safeInput = Math.max(0L, inputTokens);
        long safeOutput = Math.max(0L, outputTokens);
        long safeCached = Math.max(0L, Math.min(cachedInputTokens, safeInput));
        long safeOther = Math.max(0L, otherTokens);
        Instant effectiveAt = usageTimestamp != null ? usageTimestamp : Instant.now();

        if ("CALL_FAILED_NO_USAGE".equalsIgnoreCase(metadataSource)) {
            return new CostCalculationResult(
                    null, null, null, null, null,
                    null, null, STATUS_FAILED, Instant.now());
        }

        if ("METADATA_UNAVAILABLE".equalsIgnoreCase(metadataSource)) {
            return new CostCalculationResult(
                    null, null, null, null, null,
                    null, null, STATUS_METADATA_UNAVAILABLE, Instant.now());
        }

        Optional<InterviewAiPricingProperties.ModelRate> rateOpt = resolvePricing(provider, model, effectiveAt);
        if (rateOpt.isEmpty()) {
            return new CostCalculationResult(
                    null, null, null, null, null,
                    null, null, STATUS_UNPRICED, Instant.now());
        }

        InterviewAiPricingProperties.ModelRate rate = rateOpt.get();
        // Cached input tokens are included in prompt/input tokens by OpenAI-compatible providers; subtract to avoid double counting.
        long billableUncachedInput = Math.max(0L, safeInput - safeCached);

        BigDecimal inputCost = computeTokenCost(billableUncachedInput, rate.getInputRatePerMillion());
        BigDecimal cachedCost = computeTokenCost(safeCached, rate.getCachedInputRatePerMillion());
        BigDecimal outputCost = computeTokenCost(safeOutput, rate.getOutputRatePerMillion());
        BigDecimal otherCost = computeTokenCost(safeOther, rate.getOtherTokenRatePerMillion());
        BigDecimal totalCost = inputCost.add(outputCost).add(cachedCost).add(otherCost)
                .setScale(8, RoundingMode.HALF_UP);

        String currency = (rate.getCurrency() != null && !rate.getCurrency().isBlank())
                ? rate.getCurrency().trim().toUpperCase()
                : pricingProperties.getDefaultCurrency();
        String version = (rate.getPricingVersion() != null && !rate.getPricingVersion().isBlank())
                ? rate.getPricingVersion().trim()
                : pricingProperties.getPricingVersion();

        return new CostCalculationResult(
                inputCost, outputCost, cachedCost, otherCost, totalCost,
                currency, version, STATUS_CALCULATED, Instant.now());
    }

    public void scheduleOutboxCostCalculation(UUID outboxId) {
        if (outboxId == null) return;
        if (billingProperties.isCostCalculationAsyncEnabled() && usageCalculationExecutor != null) {
            try {
                usageCalculationExecutor.execute(() -> calculateAndPersistForOutboxId(outboxId));
                return;
            } catch (Exception ex) {
                log.warn("[AI_COST_CALCULATION] Async executor unavailable for outboxId={}, falling back to inline calculation: {}",
                        outboxId, ex.getMessage());
            }
        }
        calculateAndPersistForOutboxId(outboxId);
    }

    @Transactional
    public void calculateAndPersistForOutboxId(UUID outboxId) {
        outboxRepository.findById(outboxId).ifPresent(row -> {
            if (STATUS_CALCULATED.equals(row.getCalculationStatus())) {
                return;
            }
            try {
                calculateAndApply(row);
                outboxRepository.save(row);
            } catch (Exception ex) {
                row.setCalculationStatus(STATUS_FAILED);
                row.setCalculationTimestamp(Instant.now());
                row.setLastError("Cost calculation failed: " + ex.getMessage());
                outboxRepository.save(row);
                log.error("[AI_COST_CALCULATION] failed usageId={} service={} provider={} model={} error={}",
                        row.getUsageId(), row.getSourceService(), row.getProvider(), row.getModel(), ex.getMessage(), ex);
            }
        });
    }

    public void calculateAndApply(InterviewAiUsageOutbox row) {
        if (!row.isCallSucceeded() && "CALL_FAILED_NO_USAGE".equalsIgnoreCase(row.getMetadataSource())) {
            row.setInputCost(null);
            row.setOutputCost(null);
            row.setCachedInputCost(null);
            row.setOtherCost(null);
            row.setTotalCost(null);
            row.setCurrency(null);
            row.setPricingVersion(null);
            row.setCalculationStatus(STATUS_FAILED);
            row.setCalculationTimestamp(Instant.now());
            log.warn("[AI_COST_CALCULATION] skipped_failed_call usageId={} service={} provider={} model={} status={} metadataSource={}",
                    row.getUsageId(), row.getSourceService(), row.getProvider(), row.getModel(),
                    STATUS_FAILED, row.getMetadataSource());
            return;
        }
        CostCalculationResult result = calculateCost(
                row.getProvider(),
                row.getModel(),
                row.getInputTokens(),
                row.getOutputTokens(),
                row.getCachedInputTokens(),
                row.getOtherTokens(),
                row.getMetadataSource(),
                row.getUsageTimestamp());

        row.setInputCost(result.inputCost());
        row.setOutputCost(result.outputCost());
        row.setCachedInputCost(result.cachedInputCost());
        row.setOtherCost(result.otherCost());
        row.setTotalCost(result.totalCost());
        row.setCurrency(result.currency());
        row.setPricingVersion(result.pricingVersion());
        row.setCalculationStatus(result.calculationStatus());
        row.setCalculationTimestamp(result.calculationTimestamp());

        if (!STATUS_CALCULATED.equals(result.calculationStatus())) {
            log.warn("[AI_COST_CALCULATION] non_calculated usageId={} service={} provider={} model={} inputTokens={} outputTokens={} pricingVersion={} totalCost={} currency={} status={} metadataSource={}",
                    row.getUsageId(), row.getSourceService(), row.getProvider(), row.getModel(),
                    row.getInputTokens(), row.getOutputTokens(), "NONE", "NULL", "NONE",
                    result.calculationStatus(), row.getMetadataSource());
        } else {
            log.info("[AI_COST_CALCULATION] completed usageId={} service={} provider={} model={} inputTokens={} outputTokens={} pricingVersion={} totalCost={} currency={} status={}",
                    row.getUsageId(), row.getSourceService(), row.getProvider(), row.getModel(),
                    row.getInputTokens(), row.getOutputTokens(), result.pricingVersion(),
                    result.totalCost(), result.currency(), result.calculationStatus());
        }
    }

    public Optional<InterviewAiPricingProperties.ModelRate> resolvePricing(String provider, String model, Instant usageTimestamp) {
        if (provider == null || provider.isBlank() || model == null || model.isBlank()
                || pricingProperties == null || pricingProperties.getModels() == null) {
            return Optional.empty();
        }
        String normProvider = provider.trim();
        String normModel = model.trim();
        Instant ts = usageTimestamp != null ? usageTimestamp : Instant.now();

        return pricingProperties.getModels().stream()
                .filter(InterviewAiPricingProperties.ModelRate::isActive)
                .filter(r -> r.getProvider() != null && r.getProvider().trim().equalsIgnoreCase(normProvider))
                .filter(r -> r.getModel() != null && r.getModel().trim().equalsIgnoreCase(normModel))
                .filter(r -> r.getEffectiveDate() == null || !r.getEffectiveDate().isAfter(ts))
                .max(Comparator.comparing(r -> r.getEffectiveDate() != null ? r.getEffectiveDate() : Instant.EPOCH));
    }

    public BigDecimal computeTokenCost(long tokens, BigDecimal ratePerMillion) {
        if (tokens <= 0 || ratePerMillion == null) {
            return BigDecimal.ZERO.setScale(8, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(tokens)
                .divide(ONE_MILLION, 12, RoundingMode.HALF_UP)
                .multiply(ratePerMillion)
                .setScale(8, RoundingMode.HALF_UP);
    }
}
