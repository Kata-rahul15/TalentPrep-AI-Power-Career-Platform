package com.talentprep.payment.dto.response;

import com.talentprep.payment.entity.enums.CostStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record AiUsageRecordResponse(
        UUID id,
        String usageId,
        UUID userId,
        String sourceService,
        String featureName,
        String operationName,
        String provider,
        String model,
        long inputTokens,
        long outputTokens,
        long cachedInputTokens,
        long otherTokens,
        long totalTokens,
        boolean callSucceeded,
        BigDecimal inputCost,
        BigDecimal outputCost,
        BigDecimal cachedInputCost,
        BigDecimal otherCost,
        BigDecimal costAmount,
        String costCurrency,
        String pricingVersion,
        CostStatus costStatus,
        String calculationStatus,
        Instant usageTimestamp
) {
    public AiUsageRecordResponse(
            UUID id,
            String usageId,
            UUID userId,
            String sourceService,
            String featureName,
            String operationName,
            String provider,
            String model,
            long inputTokens,
            long outputTokens,
            long cachedInputTokens,
            boolean callSucceeded,
            BigDecimal costAmount,
            String costCurrency,
            String pricingVersion,
            CostStatus costStatus,
            Instant usageTimestamp) {
        this(id, usageId, userId, sourceService, featureName, operationName, provider, model,
                inputTokens, outputTokens, cachedInputTokens, 0L, inputTokens + outputTokens, callSucceeded,
                null, null, null, null, costAmount, costCurrency, pricingVersion, costStatus,
                costStatus != null ? costStatus.name() : "PENDING", usageTimestamp);
    }
}
