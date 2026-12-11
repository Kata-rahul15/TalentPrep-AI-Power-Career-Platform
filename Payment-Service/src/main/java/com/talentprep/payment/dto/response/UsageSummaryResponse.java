package com.talentprep.payment.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record UsageSummaryResponse(
        Instant periodStart,
        Instant periodEnd,
        long totalAiRequests,
        long totalInputTokens,
        long totalOutputTokens,
        BigDecimal estimatedCostUsd,
        String costCurrency,
        BigDecimal usdToInrRate,
        long pricedRequests,
        long unpricedRequests,
        List<QuotaStatusItem> quotas,
        List<FeatureSpendingItem> spendingByCategory,
        List<DailyUsagePoint> dailyTrend
) {
    public UsageSummaryResponse(
            Instant periodStart,
            Instant periodEnd,
            long totalAiRequests,
            long totalInputTokens,
            long totalOutputTokens,
            List<QuotaStatusItem> quotas) {
        this(periodStart, periodEnd, totalAiRequests, totalInputTokens, totalOutputTokens,
                BigDecimal.ZERO, "USD", new BigDecimal("85.00"), 0L, 0L, quotas, List.of(), List.of());
    }

    public record FeatureSpendingItem(
            String categoryKey,
            String label,
            long requests,
            long inputTokens,
            long outputTokens,
            BigDecimal estimatedCostUsd,
            long pricedRequests,
            long unpricedRequests
    ) {}

    public record DailyUsagePoint(
            String date,
            long requests,
            long inputTokens,
            long outputTokens,
            BigDecimal estimatedCostUsd
    ) {}
}
