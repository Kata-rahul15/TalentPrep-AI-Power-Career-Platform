package com.talentprep.payment.service;

import com.talentprep.payment.client.ActivityServiceInternalClient;
import com.talentprep.payment.client.AuthServiceInternalClient;
import com.talentprep.payment.dto.request.AdminUpdatePlanRequest;
import com.talentprep.payment.dto.response.AiUsageRecordResponse;
import com.talentprep.payment.dto.response.BillingOverviewResponse;
import com.talentprep.payment.dto.response.PaymentTransactionResponse;
import com.talentprep.payment.entity.*;
import com.talentprep.payment.entity.enums.*;
import com.talentprep.payment.exception.PaymentException;
import com.talentprep.payment.repository.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class AdminBillingService {

    private final PaymentTransactionRepository txRepository;
    private final PaymentOrderRepository orderRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final WebhookEventRepository webhookRepository;
    private final OutboxEventRepository outboxRepository;
    private final AiUsageRecordRepository usageRepository;
    private final ScheduledJobExecutionRepository jobRepository;
    private final ModelPricingRepository pricingRepository;
    private final AdminAuditLogRepository auditLogRepository;
    private final QuotaUsageRepository quotaUsageRepository;
    private final PlatformSettingRepository settingRepository;
    private final SubscriptionService subscriptionService;
    private final PaymentService paymentService;
    private final UsageIngestionService usageIngestionService;
    private final AuthServiceInternalClient authClient;
    private final ActivityServiceInternalClient activityClient;

    public AdminBillingService(
            PaymentTransactionRepository txRepository,
            PaymentOrderRepository orderRepository,
            SubscriptionRepository subscriptionRepository,
            WebhookEventRepository webhookRepository,
            OutboxEventRepository outboxRepository,
            AiUsageRecordRepository usageRepository,
            ScheduledJobExecutionRepository jobRepository,
            ModelPricingRepository pricingRepository,
            AdminAuditLogRepository auditLogRepository,
            QuotaUsageRepository quotaUsageRepository,
            PlatformSettingRepository settingRepository,
            SubscriptionService subscriptionService,
            PaymentService paymentService,
            UsageIngestionService usageIngestionService,
            AuthServiceInternalClient authClient,
            ActivityServiceInternalClient activityClient) {
        this.txRepository = txRepository;
        this.orderRepository = orderRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.webhookRepository = webhookRepository;
        this.outboxRepository = outboxRepository;
        this.usageRepository = usageRepository;
        this.jobRepository = jobRepository;
        this.pricingRepository = pricingRepository;
        this.auditLogRepository = auditLogRepository;
        this.quotaUsageRepository = quotaUsageRepository;
        this.settingRepository = settingRepository;
        this.subscriptionService = subscriptionService;
        this.paymentService = paymentService;
        this.usageIngestionService = usageIngestionService;
        this.authClient = authClient;
        this.activityClient = activityClient;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getOverview() {
        long liveRevenueMinor = txRepository.sumAmountMinorByModeAndStatus(PaymentMode.LIVE, PaymentStatus.SUCCEEDED);
        long liveRefundedMinor = txRepository.sumRefundedMinorByMode(PaymentMode.LIVE);
        long testVolumeMinor = txRepository.sumAmountMinorByModeAndStatus(PaymentMode.TEST, PaymentStatus.SUCCEEDED);
        long dummyVolumeMinor = txRepository.sumAmountMinorByModeAndStatus(PaymentMode.DUMMY, PaymentStatus.SUCCEEDED);

        long totalInputTokens = usageRepository.sumTotalInputTokens();
        long totalOutputTokens = usageRepository.sumTotalOutputTokens();
        Map<String, Object> authStats = authClient.getAuthStats();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("liveRevenueMinor", liveRevenueMinor);
        result.put("liveRefundedMinor", liveRefundedMinor);
        result.put("netLiveRevenueMinor", Math.max(0L, liveRevenueMinor - liveRefundedMinor));
        result.put("testModeVolumeMinor", testVolumeMinor);
        result.put("dummyModeVolumeMinor", dummyVolumeMinor);
        result.put("succeededPaymentsCount", txRepository.countByStatus(PaymentStatus.SUCCEEDED));
        result.put("failedPaymentsCount", txRepository.countByStatus(PaymentStatus.FAILED));
        result.put("failedWebhooksCount", webhookRepository.countByProcessingStatus(WebhookProcessingStatus.FAILED));
        result.put("deadLetterOutboxCount", outboxRepository.countByStatus(OutboxStatus.DEAD_LETTER));
        result.put("pendingUsageCostCount", usageRepository.countByCostStatusIn(
                List.of(CostStatus.PENDING, CostStatus.PRICING_MISSING, CostStatus.UNPRICED, CostStatus.METADATA_UNAVAILABLE)));
        result.put("failedJobsCount", jobRepository.countByStatus(JobExecutionStatus.FAILED));
        result.put("totalAiCostUsd", usageRepository.sumTotalCostAmount());
        result.put("totalAiRequests", usageRepository.count());
        result.put("totalInputTokens", totalInputTokens);
        result.put("totalOutputTokens", totalOutputTokens);
        result.put("totalAiTokens", totalInputTokens + totalOutputTokens);
        result.put("activeSubscriptionsCount", subscriptionRepository.countByStatus(SubscriptionStatus.ACTIVE));
        result.put("expiredSubscriptionsCount", subscriptionRepository.countByStatus(SubscriptionStatus.EXPIRED));
        result.put("cancelledSubscriptionsCount", subscriptionRepository.countByStatus(SubscriptionStatus.CANCELLED));
        result.put("revokedSubscriptionsCount", subscriptionRepository.countByStatus(SubscriptionStatus.REVOKED));
        result.put("authStats", authStats);
        return result;
    }

    @Transactional
    public List<Map<String, Object>> searchUsers(String query) {
        List<Map<String, Object>> authUsers = authClient.searchUsers(query);
        List<Map<String, Object>> enriched = new ArrayList<>();
        for (Map<String, Object> user : authUsers) {
            Map<String, Object> row = new LinkedHashMap<>(user);
            Object rawUserId = user.get("userId");
            if (rawUserId != null) {
                try {
                    UUID uid = UUID.fromString(String.valueOf(rawUserId));
                    BillingOverviewResponse billing = subscriptionService.getBillingOverview(uid);
                    row.put("billing", billing);
                    subscriptionRepository.findFirstByUserIdAndStatusOrderByCurrentPeriodEndDesc(uid, SubscriptionStatus.ACTIVE)
                            .ifPresent(sub -> row.put("activeSubscriptionId", sub.getId()));
                } catch (Exception ignored) {}
            }
            enriched.add(row);
        }
        return enriched;
    }

    @Transactional
    public Map<String, Object> getUserBillingDetail(UUID userId) {
        BillingOverviewResponse overview = subscriptionService.getBillingOverview(userId);
        List<Subscription> subs = subscriptionRepository.findAllByUserIdOrderByCreatedAtDesc(userId);
        Page<PaymentTransactionResponse> txs = paymentService.getUserHistory(userId, null, Pageable.ofSize(20));
        Page<AiUsageRecordResponse> usageHistory = usageRepository
                .findAllByUserIdOrderByUsageTimestampDesc(userId, PageRequest.of(0, 20))
                .map(usageIngestionService::toResponse);

        List<Object[]> usageAgg = usageRepository.summarizeTotalsForUser(userId);
        Map<String, Object> aiSummary = new LinkedHashMap<>();
        if (!usageAgg.isEmpty()) {
            Object[] row = usageAgg.get(0);
            long reqs = ((Number) row[0]).longValue();
            long inTok = ((Number) row[1]).longValue();
            long outTok = ((Number) row[2]).longValue();
            aiSummary.put("requests", reqs);
            aiSummary.put("inputTokens", inTok);
            aiSummary.put("outputTokens", outTok);
            aiSummary.put("totalTokens", inTok + outTok);
            aiSummary.put("costUsd", row[3]);
        } else {
            aiSummary.put("requests", 0L);
            aiSummary.put("inputTokens", 0L);
            aiSummary.put("outputTokens", 0L);
            aiSummary.put("totalTokens", 0L);
            aiSummary.put("costUsd", BigDecimal.ZERO);
        }

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("authProfile", authClient.getUserById(userId).orElse(null));
        detail.put("overview", overview);
        detail.put("subscriptions", subs);
        detail.put("transactions", txs.getContent());
        detail.put("aiUsageSummary", aiSummary);
        detail.put("recentAiUsage", usageHistory.getContent());
        detail.put("resumeSummary", activityClient.getUserResumeSummary(userId));
        detail.put("interviewSummary", activityClient.getUserInterviewSummary(userId));
        detail.put("auditLogs", auditLogRepository.findAllByTargetUserIdOrderByCreatedAtDesc(userId, PageRequest.of(0, 20)).getContent());
        return detail;
    }

    @Transactional(readOnly = true)
    public Page<Subscription> listSubscriptions(
            SubscriptionStatus status,
            PlanCode planCode,
            SubscriptionSource source,
            UUID userId,
            Pageable pageable) {
        return subscriptionRepository.searchAdminSubscriptions(status, planCode, source, userId, pageable);
    }

    @Transactional(readOnly = true)
    public Page<PaymentTransactionResponse> listTransactions(PaymentMode mode, PaymentStatus status, String query, Pageable pageable) {
        if ((query == null || query.isBlank()) && mode != null && status == null) {
            return txRepository.findAllByPaymentModeOrderByCreatedAtDesc(mode, pageable)
                    .map(paymentService::toTransactionResponse);
        }
        if ((query == null || query.isBlank()) && mode == null && status != null) {
            return txRepository.findAllByStatusOrderByCreatedAtDesc(status, pageable)
                    .map(paymentService::toTransactionResponse);
        }
        return txRepository.searchAdminTransactions(mode, status, query == null ? "" : query.trim(), pageable)
                .map(paymentService::toTransactionResponse);
    }

    @Transactional(readOnly = true)
    public String exportTransactionsCsv(PaymentMode mode, PaymentStatus status, String query) {
        Page<PaymentTransactionResponse> page = listTransactions(mode, status, query, PageRequest.of(0, 1000));
        StringBuilder sb = new StringBuilder();
        sb.append("transactionId,paymentOrderId,userId,provider,providerPaymentId,paymentMode,status,refundStatus,amountMinor,refundedAmountMinor,currency,paidAt,createdAt\n");
        for (PaymentTransactionResponse tx : page.getContent()) {
            sb.append(csvSafe(tx.transactionId())).append(',')
                    .append(csvSafe(tx.paymentOrderId())).append(',')
                    .append(csvSafe(tx.userId())).append(',')
                    .append(csvSafe(tx.provider())).append(',')
                    .append(csvSafe(tx.providerPaymentId())).append(',')
                    .append(csvSafe(tx.paymentMode())).append(',')
                    .append(csvSafe(tx.status())).append(',')
                    .append(csvSafe(tx.refundStatus())).append(',')
                    .append(tx.amountMinor()).append(',')
                    .append(tx.refundedAmountMinor()).append(',')
                    .append(csvSafe(tx.currency())).append(',')
                    .append(csvSafe(tx.paidAt())).append(',')
                    .append(csvSafe(tx.createdAt())).append('\n');
        }
        return sb.toString();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getUsageCostReport() {
        List<Map<String, Object>> byService = usageRepository.summarizeBySourceService().stream().map(row -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("sourceService", row[0]);
            m.put("requests", row[1]);
            m.put("inputTokens", row[2]);
            m.put("outputTokens", row[3]);
            m.put("costUsd", row[4]);
            return m;
        }).toList();

        List<Map<String, Object>> byModel = usageRepository.summarizeByProviderAndModel().stream().map(row -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("provider", row[0]);
            m.put("model", row[1]);
            m.put("requests", row[2]);
            m.put("inputTokens", row[3]);
            m.put("outputTokens", row[4]);
            m.put("costUsd", row[5]);
            return m;
        }).toList();

        List<Map<String, Object>> byFeature = usageRepository.summarizeByFeature().stream().map(row -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("featureName", row[0]);
            m.put("requests", row[1]);
            m.put("inputTokens", row[2]);
            m.put("outputTokens", row[3]);
            m.put("costUsd", row[4]);
            return m;
        }).toList();

        List<Map<String, Object>> topUsers = usageRepository.summarizeByUser(PageRequest.of(0, 15)).stream().map(row -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("userId", row[0]);
            m.put("requests", row[1]);
            m.put("inputTokens", row[2]);
            m.put("outputTokens", row[3]);
            m.put("costUsd", row[4]);
            return m;
        }).toList();

        List<Map<String, Object>> exceedingQuotas = quotaUsageRepository.findExceedingActiveQuotas(Instant.now()).stream()
                .map(q -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("userId", q.getUserId());
                    m.put("featureKey", q.getFeatureKey());
                    m.put("planCode", q.getPlanCode());
                    m.put("limitCount", q.getLimitCount());
                    m.put("reservedCount", q.getReservedCount());
                    m.put("consumedCount", q.getConsumedCount());
                    m.put("periodEnd", q.getPeriodEnd());
                    return m;
                }).toList();

        long totalInput = usageRepository.sumTotalInputTokens();
        long totalOutput = usageRepository.sumTotalOutputTokens();

        BigDecimal totalCost = usageRepository.sumTotalCostAmount();
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("totalCostUsd", totalCost);
        report.put("totalRequests", usageRepository.count());
        report.put("totalInputTokens", totalInput);
        report.put("totalOutputTokens", totalOutput);
        report.put("totalTokens", totalInput + totalOutput);
        report.put("byService", byService);
        report.put("byModel", byModel);
        report.put("byFeature", byFeature);
        report.put("topUsers", topUsers);
        report.put("usersExceedingQuota", exceedingQuotas);
        report.put("dailyTrend", buildAiDailyTrend(Instant.now().minus(30, ChronoUnit.DAYS), Instant.now()));
        report.put("pricingCatalog", pricingRepository.findAllByOrderByProviderAscModelAscEffectiveFromDesc());
        return report;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getAnalytics(String range, Instant customFrom, Instant customTo) {
        Instant now = Instant.now();
        int days = switch (range == null ? "30d" : range.toLowerCase()) {
            case "today", "1d" -> 1;
            case "7d" -> 7;
            case "90d" -> 90;
            default -> 30;
        };
        Instant from = customFrom != null ? customFrom : now.minus(Math.max(1, days - 1), ChronoUnit.DAYS).truncatedTo(ChronoUnit.DAYS);
        Instant to = customTo != null ? customTo : now;
        if (from.isAfter(to)) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE", "'from' must be before 'to'.");
        }
        int windowDays = Math.max(1, Math.min(90, (int) ChronoUnit.DAYS.between(from, to) + 1));

        List<PaymentTransaction> txs = txRepository.findAllByCreatedAtBetweenOrderByCreatedAtAsc(from, to);
        Map<LocalDate, long[]> revenueBuckets = initDayArrayBuckets(from, to, 2);
        long succeeded = 0;
        long failed = 0;
        for (PaymentTransaction tx : txs) {
            LocalDate day = tx.getCreatedAt().atZone(ZoneOffset.UTC).toLocalDate();
            long[] vals = revenueBuckets.get(day);
            if (tx.getStatus() == PaymentStatus.SUCCEEDED) {
                succeeded++;
                if (vals != null) {
                    if (tx.getPaymentMode() == PaymentMode.LIVE) {
                        vals[0] += tx.getAmountMinor();
                    } else {
                        vals[1] += tx.getAmountMinor();
                    }
                }
            } else if (tx.getStatus() == PaymentStatus.FAILED) {
                failed++;
            }
        }

        List<Map<String, Object>> revenueTrend = revenueBuckets.entrySet().stream().map(e -> {
            Map<String, Object> pt = new LinkedHashMap<>();
            pt.put("date", e.getKey().toString());
            pt.put("liveRevenueMinor", e.getValue()[0]);
            pt.put("testVolumeMinor", e.getValue()[1]);
            return pt;
        }).toList();

        double paymentSuccessRate = (succeeded + failed) > 0
                ? Math.round((succeeded * 1000.0) / (succeeded + failed)) / 10.0
                : 100.0;

        Map<String, Object> authStats = authClient.getAuthStats();
        long totalUsers = toLong(authStats.get("totalUsers"));
        @SuppressWarnings("unchecked")
        Map<String, Object> planDistribution = authStats.get("planDistribution") instanceof Map<?, ?> m
                ? (Map<String, Object>) m
                : Collections.emptyMap();
        long proUsers = toLong(planDistribution.get("PRO")) + toLong(planDistribution.get("PRO_PLUS"));
        double conversionRate = totalUsers > 0 ? Math.round((proUsers * 1000.0) / totalUsers) / 10.0 : 0.0;

        Map<String, Object> analytics = new LinkedHashMap<>();
        analytics.put("from", from);
        analytics.put("to", to);
        analytics.put("range", range);
        analytics.put("revenueTrend", revenueTrend);
        analytics.put("paymentSuccessRate", paymentSuccessRate);
        analytics.put("succeededPayments", succeeded);
        analytics.put("failedPayments", failed);
        analytics.put("conversionRate", conversionRate);
        analytics.put("planDistribution", planDistribution);
        analytics.put("aiTrend", buildAiDailyTrend(from, to));
        analytics.put("authStats", authStats);
        analytics.put("resumeActivity", activityClient.getResumePlatformSummary(windowDays));
        analytics.put("interviewActivity", activityClient.getInterviewPlatformSummary(windowDays));
        return analytics;
    }

    @Transactional(readOnly = true)
    public Page<AiUsageRecordResponse> listUsageRecords(Pageable pageable) {
        return usageRepository.findAll(PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                        Sort.by(Sort.Direction.DESC, "usageTimestamp")))
                .map(usageIngestionService::toResponse);
    }

    @Transactional(readOnly = true)
    public Page<WebhookEvent> listWebhookEvents(WebhookProcessingStatus status, Pageable pageable) {
        if (status != null) {
            return webhookRepository.findAllByProcessingStatusOrderByReceivedAtDesc(status, pageable);
        }
        return webhookRepository.findAllByOrderByReceivedAtDesc(pageable);
    }

    @Transactional(readOnly = true)
    public Page<ScheduledJobExecution> listJobExecutions(Pageable pageable) {
        return jobRepository.findAllByOrderByStartedAtDesc(pageable);
    }

    @Transactional(readOnly = true)
    public Page<AdminAuditLog> listAuditLogs(String query, String action, UUID targetUserId, Pageable pageable) {
        if ((query == null || query.isBlank()) && (action == null || action.isBlank()) && targetUserId == null) {
            return auditLogRepository.findAllByOrderByCreatedAtDesc(pageable);
        }
        return auditLogRepository.searchLogs(
                query != null ? query.trim() : "",
                action != null ? action.trim() : "",
                targetUserId,
                pageable);
    }

    @Transactional(readOnly = true)
    public List<ModelPricing> listPricingCatalog() {
        return pricingRepository.findAllByOrderByProviderAscModelAscEffectiveFromDesc();
    }

    @Transactional
    public void recordPlanUpdateAudit(UUID adminId, String adminEmail, PlanCode planCode, AdminUpdatePlanRequest req) {
        auditLogRepository.save(AdminAuditLog.builder()
                .adminUserId(adminId)
                .adminEmail(adminEmail)
                .action("UPDATE_PLAN_" + planCode.name())
                .reason("Admin updated plan configuration for " + planCode.name())
                .metadata(String.format("{\"amountMinor\":%d,\"durationDays\":%d,\"active\":%s}",
                        req.amountMinor(), req.durationDays(), req.active()))
                .build());
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getPlatformSettings() {
        Map<String, Object> settings = new LinkedHashMap<>();
        for (PlatformSetting s : settingRepository.findAll()) {
            settings.put(s.getSettingKey(), s.getSettingValue());
        }
        settings.putIfAbsent("registrationEnabled", "true");
        settings.putIfAbsent("maintenanceMode", "false");
        settings.putIfAbsent("aiMonthlyCostAlertUsd", "100.00");
        settings.putIfAbsent("checkoutEnabled", "true");
        return settings;
    }

    @Transactional
    public Map<String, Object> updatePlatformSettings(UUID adminId, String adminEmail, Map<String, Object> updates) {
        if (updates == null || updates.isEmpty()) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "EMPTY_SETTINGS", "No settings provided.");
        }

        Set<String> allowedKeys = Set.of("registrationEnabled", "maintenanceMode", "aiMonthlyCostAlertUsd", "checkoutEnabled");
        for (Map.Entry<String, Object> entry : updates.entrySet()) {
            String key = entry.getKey();
            if (!allowedKeys.contains(key)) {
                throw new PaymentException(HttpStatus.BAD_REQUEST, "INVALID_SETTING_KEY", "Unsupported setting key: " + key);
            }
            String val = entry.getValue() == null ? "" : String.valueOf(entry.getValue()).trim();
            if ("aiMonthlyCostAlertUsd".equals(key)) {
                try {
                    BigDecimal threshold = new BigDecimal(val);
                    if (threshold.compareTo(BigDecimal.ZERO) < 0) {
                        throw new IllegalArgumentException("Threshold must be >= 0");
                    }
                } catch (Exception ex) {
                    throw new PaymentException(HttpStatus.BAD_REQUEST, "INVALID_SETTING_VALUE", "Invalid AI cost threshold: " + val);
                }
            } else if (!"true".equalsIgnoreCase(val) && !"false".equalsIgnoreCase(val)) {
                throw new PaymentException(HttpStatus.BAD_REQUEST, "INVALID_SETTING_VALUE", "Boolean expected for " + key);
            } else {
                val = val.toLowerCase();
            }

            PlatformSetting setting = settingRepository.findById(key)
                    .orElseGet(() -> PlatformSetting.builder().settingKey(key).build());
            setting.setSettingValue(val);
            setting.setUpdatedByAdminId(adminId);
            settingRepository.save(setting);

            if ("registrationEnabled".equals(key)) {
                authClient.updateRegistrationEnabled(Boolean.parseBoolean(val));
            }
        }

        auditLogRepository.save(AdminAuditLog.builder()
                .adminUserId(adminId)
                .adminEmail(adminEmail)
                .action("UPDATE_PLATFORM_SETTINGS")
                .reason("Updated platform operational settings: " + String.join(", ", updates.keySet()))
                .metadata(updates.toString())
                .build());

        return getPlatformSettings();
    }

    private List<Map<String, Object>> buildAiDailyTrend(Instant from, Instant to) {
        List<AiUsageRecord> records = usageRepository.findAllByUsageTimestampBetweenOrderByUsageTimestampAsc(from, to);
        Map<LocalDate, BigDecimal> costBuckets = new LinkedHashMap<>();
        Map<LocalDate, long[]> tokenBuckets = initDayArrayBuckets(from, to, 2);
        for (LocalDate d : tokenBuckets.keySet()) {
            costBuckets.put(d, BigDecimal.ZERO);
        }
        for (AiUsageRecord r : records) {
            LocalDate day = r.getUsageTimestamp().atZone(ZoneOffset.UTC).toLocalDate();
            long[] vals = tokenBuckets.get(day);
            if (vals != null) {
                vals[0] += 1;
                vals[1] += r.getInputTokens() + r.getOutputTokens();
            }
            if (r.getCostAmount() != null && costBuckets.containsKey(day)) {
                costBuckets.put(day, costBuckets.get(day).add(r.getCostAmount()));
            }
        }
        return tokenBuckets.entrySet().stream().map(e -> {
            Map<String, Object> pt = new LinkedHashMap<>();
            pt.put("date", e.getKey().toString());
            pt.put("requests", e.getValue()[0]);
            pt.put("tokens", e.getValue()[1]);
            pt.put("costUsd", costBuckets.getOrDefault(e.getKey(), BigDecimal.ZERO));
            return pt;
        }).toList();
    }

    private Map<LocalDate, long[]> initDayArrayBuckets(Instant from, Instant to, int width) {
        Map<LocalDate, long[]> map = new LinkedHashMap<>();
        LocalDate start = from.atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate end = to.atZone(ZoneOffset.UTC).toLocalDate();
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            map.put(d, new long[width]);
        }
        return map;
    }

    private long toLong(Object val) {
        if (val instanceof Number n) return n.longValue();
        if (val instanceof String s && !s.isBlank()) {
            try { return Long.parseLong(s.trim()); } catch (NumberFormatException ignored) {}
        }
        return 0L;
    }

    private String csvSafe(Object value) {
        if (value == null) return "";
        String s = String.valueOf(value).replace("\"", "\"\"");
        if (s.contains(",") || s.contains("\"") || s.contains("\n")) {
            return "\"" + s + "\"";
        }
        return s;
    }
}
