package com.talentprep.payment.service;

import com.talentprep.payment.config.PaymentProperties;
import com.talentprep.payment.dto.internal.BatchUsageRequest;
import com.talentprep.payment.dto.internal.IngestUsageRequest;
import com.talentprep.payment.dto.internal.UsageIngestionResponse;
import com.talentprep.payment.dto.response.AiUsageRecordResponse;
import com.talentprep.payment.dto.response.QuotaStatusItem;
import com.talentprep.payment.dto.response.UsageSummaryResponse;
import com.talentprep.payment.entity.AiUsageDailyAggregate;
import com.talentprep.payment.entity.AiUsageRecord;
import com.talentprep.payment.entity.enums.CostStatus;
import com.talentprep.payment.repository.AiUsageDailyAggregateRepository;
import com.talentprep.payment.repository.AiUsageRecordRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class UsageIngestionService {

    private static final String CAT_RESUME_ANALYSIS = "RESUME_ANALYSIS";
    private static final String CAT_CAREER_AGENT = "CAREER_AGENT";
    private static final String CAT_INTERVIEW_AI = "INTERVIEW_AI";
    private static final String CAT_RESUME_EMBEDDINGS = "RESUME_EMBEDDINGS";
    private static final String CAT_OTHER_AI_OPERATIONS = "OTHER_AI_OPERATIONS";

    private final AiUsageRecordRepository usageRepository;
    private final AiUsageDailyAggregateRepository aggregateRepository;
    private final QuotaService quotaService;
    private final UsageJobSchedulingService jobSchedulingService;
    private PaymentProperties paymentProperties;

    @Autowired(required = false)
    public void setPaymentProperties(PaymentProperties paymentProperties) {
        this.paymentProperties = paymentProperties;
    }

    public UsageIngestionService(
            AiUsageRecordRepository usageRepository,
            AiUsageDailyAggregateRepository aggregateRepository,
            QuotaService quotaService,
            UsageJobSchedulingService jobSchedulingService) {
        this.usageRepository = usageRepository;
        this.aggregateRepository = aggregateRepository;
        this.quotaService = quotaService;
        this.jobSchedulingService = jobSchedulingService;
    }

    public UsageIngestionResponse ingestSingle(IngestUsageRequest req) {
        return jobSchedulingService.ingestSingle(req);
    }

    public UsageIngestionResponse ingestBatch(BatchUsageRequest batch) {
        return jobSchedulingService.ingestBatch(batch);
    }

    @Transactional
    public int aggregateDailyUsage(LocalDate targetDateUtc) {
        Instant from = targetDateUtc.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant to = targetDateUtc.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        List<AiUsageRecord> records = usageRepository.findAllByUsageTimestampBetween(from, to);

        Map<String, AiUsageDailyAggregate> bucket = new LinkedHashMap<>();
        for (AiUsageRecord r : records) {
            String key = r.getUserId() + "|" + r.getSourceService() + "|" + r.getProvider() + "|" + r.getModel();
            AiUsageDailyAggregate agg = bucket.computeIfAbsent(key, k ->
                    aggregateRepository.findByUsageDateAndUserIdAndSourceServiceAndProviderAndModel(
                                    targetDateUtc, r.getUserId(), r.getSourceService(), r.getProvider(), r.getModel())
                            .map(existing -> {
                                existing.setTotalRequests(0L);
                                existing.setTotalInputTokens(0L);
                                existing.setTotalOutputTokens(0L);
                                existing.setTotalCachedInputTokens(0L);
                                existing.setTotalCostAmount(BigDecimal.ZERO);
                                return existing;
                            })
                            .orElseGet(() -> AiUsageDailyAggregate.builder()
                                    .usageDate(targetDateUtc)
                                    .userId(r.getUserId())
                                    .sourceService(r.getSourceService())
                                    .provider(r.getProvider())
                                    .model(r.getModel())
                                    .costCurrency(r.getCostCurrency() != null ? r.getCostCurrency() : "USD")
                                    .build()));

            agg.setTotalRequests(agg.getTotalRequests() + 1);
            agg.setTotalInputTokens(agg.getTotalInputTokens() + r.getInputTokens());
            agg.setTotalOutputTokens(agg.getTotalOutputTokens() + r.getOutputTokens());
            agg.setTotalCachedInputTokens(agg.getTotalCachedInputTokens() + r.getCachedInputTokens());
            if (r.getCostAmount() != null) {
                agg.setTotalCostAmount(agg.getTotalCostAmount().add(r.getCostAmount()));
            }
        }

        aggregateRepository.saveAll(bucket.values());
        return bucket.size();
    }

    @Transactional
    public UsageSummaryResponse getUserUsageSummary(UUID userId) {
        List<QuotaStatusItem> quotas = quotaService.getUserQuotaStatuses(userId);
        Instant start = quotas.isEmpty() ? Instant.now().minus(30, ChronoUnit.DAYS) : quotas.get(0).periodStart();
        Instant end = quotas.isEmpty() ? Instant.now() : quotas.get(0).periodEnd();

        List<AiUsageRecord> periodRecords = usageRepository.findAllByUserIdAndUsageTimestampBetween(userId, start, end);
        long input = 0L;
        long output = 0L;
        BigDecimal totalCostUsd = BigDecimal.ZERO;
        long pricedRequests = 0L;
        long unpricedRequests = 0L;

        Map<String, CategoryAccumulator> categories = initCategoryAccumulators();
        LocalDate startDate = start.atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate endDate = end.atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate trendEnd = endDate.isAfter(today) ? today : endDate;
        if (trendEnd.isBefore(startDate)) {
            trendEnd = startDate;
        }
        if (ChronoUnit.DAYS.between(startDate, trendEnd) > 62) {
            startDate = trendEnd.minusDays(62);
        }

        Map<LocalDate, DailyAccumulator> dailyBuckets = new LinkedHashMap<>();
        for (LocalDate d = startDate; !d.isAfter(trendEnd); d = d.plusDays(1)) {
            dailyBuckets.put(d, new DailyAccumulator());
        }

        for (AiUsageRecord r : periodRecords) {
            long recIn = r.getInputTokens() != null ? r.getInputTokens() : 0L;
            long recOut = r.getOutputTokens() != null ? r.getOutputTokens() : 0L;
            input += recIn;
            output += recOut;

            boolean hasCalculatedCost = r.getCostAmount() != null
                    && (r.getCostStatus() == CostStatus.CALCULATED || r.getCostStatus() == CostStatus.ESTIMATED);
            if (hasCalculatedCost) {
                totalCostUsd = totalCostUsd.add(r.getCostAmount());
                pricedRequests++;
            } else {
                unpricedRequests++;
            }

            String categoryKey = classifyCategory(r);
            CategoryAccumulator cat = categories.get(categoryKey);
            cat.requests++;
            cat.inputTokens += recIn;
            cat.outputTokens += recOut;
            if (hasCalculatedCost) {
                cat.costUsd = cat.costUsd.add(r.getCostAmount());
                cat.pricedRequests++;
            } else {
                cat.unpricedRequests++;
            }

            if (r.getUsageTimestamp() != null) {
                LocalDate day = r.getUsageTimestamp().atZone(ZoneOffset.UTC).toLocalDate();
                DailyAccumulator bucket = dailyBuckets.get(day);
                if (bucket != null) {
                    bucket.requests++;
                    bucket.inputTokens += recIn;
                    bucket.outputTokens += recOut;
                    if (hasCalculatedCost) {
                        bucket.costUsd = bucket.costUsd.add(r.getCostAmount());
                    }
                }
            }
        }

        List<UsageSummaryResponse.FeatureSpendingItem> spendingByCategory = categories.entrySet().stream()
                .map(e -> new UsageSummaryResponse.FeatureSpendingItem(
                        e.getKey(),
                        e.getValue().label,
                        e.getValue().requests,
                        e.getValue().inputTokens,
                        e.getValue().outputTokens,
                        e.getValue().costUsd.setScale(8, RoundingMode.HALF_UP),
                        e.getValue().pricedRequests,
                        e.getValue().unpricedRequests
                ))
                .toList();

        List<UsageSummaryResponse.DailyUsagePoint> dailyTrend = dailyBuckets.entrySet().stream()
                .map(e -> new UsageSummaryResponse.DailyUsagePoint(
                        e.getKey().toString(),
                        e.getValue().requests,
                        e.getValue().inputTokens,
                        e.getValue().outputTokens,
                        e.getValue().costUsd.setScale(8, RoundingMode.HALF_UP)
                ))
                .toList();

        BigDecimal usdToInrRate = (paymentProperties != null && paymentProperties.getUsdToInrRate() != null)
                ? paymentProperties.getUsdToInrRate()
                : new BigDecimal("85.00");

        return new UsageSummaryResponse(
                start,
                end,
                periodRecords.size(),
                input,
                output,
                totalCostUsd.setScale(8, RoundingMode.HALF_UP),
                "USD",
                usdToInrRate,
                pricedRequests,
                unpricedRequests,
                quotas,
                spendingByCategory,
                dailyTrend
        );
    }

    @Transactional(readOnly = true)
    public Page<AiUsageRecordResponse> getUserUsageHistory(UUID userId, Pageable pageable) {
        return getUserUsageHistory(userId, null, null, null, pageable);
    }

    @Transactional(readOnly = true)
    public Page<AiUsageRecordResponse> getUserUsageHistory(
            UUID userId,
            String featureFilter,
            LocalDate fromDate,
            LocalDate toDate,
            Pageable pageable) {
        Specification<AiUsageRecord> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("userId"), userId));

            if (fromDate != null) {
                Instant fromInstant = fromDate.atStartOfDay(ZoneOffset.UTC).toInstant();
                predicates.add(cb.greaterThanOrEqualTo(root.get("usageTimestamp"), fromInstant));
            }
            if (toDate != null) {
                Instant toExclusive = toDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
                predicates.add(cb.lessThan(root.get("usageTimestamp"), toExclusive));
            }
            if (featureFilter != null && !featureFilter.isBlank() && !"ALL".equalsIgnoreCase(featureFilter.trim())) {
                String norm = featureFilter.trim().toUpperCase();
                switch (norm) {
                    case CAT_RESUME_ANALYSIS -> predicates.add(cb.equal(cb.upper(root.get("featureName")), "RESUME_ANALYSIS"));
                    case CAT_CAREER_AGENT, "AI_CAREER_AGENT" -> predicates.add(cb.equal(cb.upper(root.get("featureName")), "AI_CAREER_AGENT"));
                    case CAT_INTERVIEW_AI, "AI_INTERVIEW" -> predicates.add(cb.or(
                            cb.equal(cb.upper(root.get("featureName")), "AI_INTERVIEW"),
                            cb.equal(cb.upper(root.get("sourceService")), "INTERVIEW_SERVICE")
                    ));
                    case CAT_RESUME_EMBEDDINGS, "RESUME_EMBEDDING" -> predicates.add(cb.equal(cb.upper(root.get("featureName")), "RESUME_EMBEDDING"));
                    case CAT_OTHER_AI_OPERATIONS -> predicates.add(cb.and(
                            cb.notEqual(cb.upper(root.get("featureName")), "RESUME_ANALYSIS"),
                            cb.notEqual(cb.upper(root.get("featureName")), "AI_CAREER_AGENT"),
                            cb.notEqual(cb.upper(root.get("featureName")), "AI_INTERVIEW"),
                            cb.notEqual(cb.upper(root.get("featureName")), "RESUME_EMBEDDING"),
                            cb.notEqual(cb.upper(root.get("sourceService")), "INTERVIEW_SERVICE")
                    ));
                    default -> predicates.add(cb.equal(cb.upper(root.get("featureName")), norm));
                }
            }

            if (query != null && Long.class != query.getResultType() && long.class != query.getResultType()) {
                query.orderBy(cb.desc(root.get("usageTimestamp")));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        return usageRepository.findAll(spec, pageable).map(this::toResponse);
    }

    public AiUsageRecordResponse toResponse(AiUsageRecord r) {
        long in = r.getInputTokens() != null ? r.getInputTokens() : 0L;
        long out = r.getOutputTokens() != null ? r.getOutputTokens() : 0L;
        long cached = r.getCachedInputTokens() != null ? r.getCachedInputTokens() : 0L;
        long other = r.getOtherTokens() != null ? r.getOtherTokens() : 0L;
        long total = (r.getTotalTokens() != null && r.getTotalTokens() > 0) ? r.getTotalTokens() : (in + out + other);
        return new AiUsageRecordResponse(
                r.getId(),
                r.getUsageId(),
                r.getUserId(),
                r.getSourceService(),
                r.getFeatureName(),
                r.getOperationName(),
                r.getProvider(),
                r.getModel(),
                in,
                out,
                cached,
                other,
                total,
                r.isCallSucceeded(),
                r.getInputCost(),
                r.getOutputCost(),
                r.getCachedInputCost(),
                r.getOtherCost(),
                r.getCostAmount(),
                r.getCostCurrency(),
                r.getPricingVersion(),
                r.getCostStatus(),
                r.getCalculationStatus(),
                r.getUsageTimestamp()
        );
    }

    private String classifyCategory(AiUsageRecord r) {
        String feature = r.getFeatureName() != null ? r.getFeatureName().trim().toUpperCase() : "";
        String source = r.getSourceService() != null ? r.getSourceService().trim().toUpperCase() : "";
        if ("RESUME_ANALYSIS".equals(feature)) {
            return CAT_RESUME_ANALYSIS;
        }
        if ("AI_CAREER_AGENT".equals(feature)) {
            return CAT_CAREER_AGENT;
        }
        if ("AI_INTERVIEW".equals(feature) || "INTERVIEW_SERVICE".equals(source)) {
            return CAT_INTERVIEW_AI;
        }
        if ("RESUME_EMBEDDING".equals(feature)) {
            return CAT_RESUME_EMBEDDINGS;
        }
        return CAT_OTHER_AI_OPERATIONS;
    }

    private Map<String, CategoryAccumulator> initCategoryAccumulators() {
        Map<String, CategoryAccumulator> map = new LinkedHashMap<>();
        map.put(CAT_RESUME_ANALYSIS, new CategoryAccumulator("Resume Analysis"));
        map.put(CAT_CAREER_AGENT, new CategoryAccumulator("Career Agent"));
        map.put(CAT_INTERVIEW_AI, new CategoryAccumulator("Interview AI"));
        map.put(CAT_RESUME_EMBEDDINGS, new CategoryAccumulator("Resume Embeddings"));
        map.put(CAT_OTHER_AI_OPERATIONS, new CategoryAccumulator("Other AI Operations"));
        return map;
    }

    private static final class CategoryAccumulator {
        final String label;
        long requests = 0L;
        long inputTokens = 0L;
        long outputTokens = 0L;
        BigDecimal costUsd = BigDecimal.ZERO;
        long pricedRequests = 0L;
        long unpricedRequests = 0L;

        CategoryAccumulator(String label) {
            this.label = label;
        }
    }

    private static final class DailyAccumulator {
        long requests = 0L;
        long inputTokens = 0L;
        long outputTokens = 0L;
        BigDecimal costUsd = BigDecimal.ZERO;
    }
}
