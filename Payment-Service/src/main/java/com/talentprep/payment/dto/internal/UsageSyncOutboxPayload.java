package com.talentprep.payment.dto.internal;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record UsageSyncOutboxPayload(
        String eventId,
        String batchId,
        UUID userId,
        String planCode,
        long deltaRequests,
        long deltaInputTokens,
        long deltaOutputTokens,
        long deltaCachedTokens,
        BigDecimal deltaCostUsd,
        String currency,
        Instant periodStart,
        Instant periodEnd,
        long usageVersion,
        Integer resumeUploadsUsed,
        Integer interviewSessionsUsed,
        Integer resumeQuotaLimit,
        Integer interviewQuotaLimit
) {
    public UsageSyncOutboxPayload(
            String eventId,
            String batchId,
            UUID userId,
            String planCode,
            long deltaRequests,
            long deltaInputTokens,
            long deltaOutputTokens,
            long deltaCachedTokens,
            BigDecimal deltaCostUsd,
            String currency,
            Instant periodStart,
            Instant periodEnd,
            long usageVersion) {
        this(eventId, batchId, userId, planCode, deltaRequests, deltaInputTokens, deltaOutputTokens,
                deltaCachedTokens, deltaCostUsd, currency, periodStart, periodEnd, usageVersion,
                null, null, null, null);
    }
}
