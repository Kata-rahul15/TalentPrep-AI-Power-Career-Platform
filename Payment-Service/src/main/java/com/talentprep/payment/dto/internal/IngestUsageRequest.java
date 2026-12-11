package com.talentprep.payment.dto.internal;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record IngestUsageRequest(
        @NotBlank String usageId,
        @NotNull UUID userId,
        @NotBlank String sourceService,
        @NotBlank String featureName,
        @NotBlank String operationName,
        String requestId,
        String sessionId,
        String interviewId,
        String answerId,
        String questionId,
        String evaluationTaskId,
        String resumeId,
        @NotBlank String provider,
        @NotBlank String model,
        @Min(0) long inputTokens,
        @Min(0) long outputTokens,
        @Min(0) long cachedInputTokens,
        Long otherTokens,
        Long totalTokens,
        String tokenBreakdown,
        @DecimalMin("0.0") BigDecimal inputCost,
        @DecimalMin("0.0") BigDecimal outputCost,
        @DecimalMin("0.0") BigDecimal cachedInputCost,
        @DecimalMin("0.0") BigDecimal otherCost,
        @DecimalMin("0.0") BigDecimal totalCost,
        String currency,
        String pricingVersion,
        String calculationStatus,
        Instant calculationTimestamp,
        Long requestDurationMs,
        String metadataSource,
        boolean callSucceeded,
        @NotNull Instant usageTimestamp
) {
    public IngestUsageRequest(
            String usageId,
            UUID userId,
            String sourceService,
            String featureName,
            String operationName,
            String requestId,
            String sessionId,
            String resumeId,
            String provider,
            String model,
            long inputTokens,
            long outputTokens,
            long cachedInputTokens,
            boolean callSucceeded,
            Instant usageTimestamp) {
        this(usageId, userId, sourceService, featureName, operationName,
                requestId, sessionId, sessionId, null, null, null, resumeId,
                provider, model, inputTokens, outputTokens, cachedInputTokens,
                0L, inputTokens + outputTokens, null,
                null, null, null, null, null,
                null, null, "UNPRICED", null, null, null,
                callSucceeded, usageTimestamp);
    }
}
