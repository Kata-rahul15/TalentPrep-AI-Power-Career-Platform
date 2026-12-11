package com.talentprep.payment.job;

import com.talentprep.payment.service.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

@Component
@ConditionalOnProperty(prefix = "talentprep.jobs", name = "enabled", havingValue = "true", matchIfMissing = true)
public class BillingScheduledJobs {

    private static final Logger log = LoggerFactory.getLogger(BillingScheduledJobs.class);
    private static final DateTimeFormatter MINUTE_BUCKET = DateTimeFormatter.ofPattern("yyyyMMddHHmm").withZone(ZoneOffset.UTC);

    private final ScheduledJobService jobService;
    private final OutboxService outboxService;
    private final UsageIngestionService usageService;
    private final UsageJobSchedulingService usageJobSchedulingService;
    private final ReconciliationService reconciliationService;
    private final SubscriptionService subscriptionService;
    private final PaymentWebhookService webhookService;
    private final QuotaService quotaService;

    public BillingScheduledJobs(
            ScheduledJobService jobService,
            OutboxService outboxService,
            UsageIngestionService usageService,
            UsageJobSchedulingService usageJobSchedulingService,
            ReconciliationService reconciliationService,
            SubscriptionService subscriptionService,
            PaymentWebhookService webhookService,
            QuotaService quotaService) {
        this.jobService = jobService;
        this.outboxService = outboxService;
        this.usageService = usageService;
        this.usageJobSchedulingService = usageJobSchedulingService;
        this.reconciliationService = reconciliationService;
        this.subscriptionService = subscriptionService;
        this.webhookService = webhookService;
        this.quotaService = quotaService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recoverOnStartup() {
        log.info("[JOBS] Running startup recovery sweep...");
        String minuteKey = "startup-" + Instant.now().truncatedTo(ChronoUnit.MINUTES);
        safeRun("STARTUP_OUTBOX_RECOVERY", minuteKey, outboxService::deliverPendingBatch);
        safeRun("STARTUP_USAGE_BATCH_RECOVERY", minuteKey,
                () -> usageJobSchedulingService.reconcileUsageAndBatches() + usageJobSchedulingService.processDueBatches());
        safeRun("STARTUP_EXPIRATION_SWEEP", minuteKey, subscriptionService::expireElapsedSubscriptions);
        safeRun("STARTUP_WEBHOOK_RECOVERY", minuteKey, webhookService::retryScheduledWebhooks);
        safeRun("STARTUP_PAYMENT_RECONCILIATION", minuteKey, reconciliationService::reconcilePendingOrders);
    }

    @Scheduled(fixedDelayString = "${talentprep.jobs.outbox-interval-ms:10000}")
    public void deliverOutboxEvents() {
        String key = "outbox-" + Instant.now().truncatedTo(ChronoUnit.SECONDS).getEpochSecond() / 10;
        jobService.runWithLease("OUTBOX_DELIVERY", key, outboxService::deliverPendingBatch);
    }

    @Scheduled(fixedDelayString = "${talentprep.jobs.usage-batch-schedule-interval-ms:15000}")
    public void scheduleUsageBatches() {
        String key = "usage-sched-" + Instant.now().truncatedTo(ChronoUnit.SECONDS).getEpochSecond() / 15;
        jobService.runWithLease("USAGE_BATCH_SCHEDULING", key, usageJobSchedulingService::createAndScheduleBatches);
    }

    @Scheduled(fixedDelayString = "${talentprep.jobs.usage-batch-process-interval-ms:10000}")
    public void processUsageBatches() {
        String key = "usage-proc-" + Instant.now().truncatedTo(ChronoUnit.SECONDS).getEpochSecond() / 10;
        jobService.runWithLease("USAGE_BATCH_PROCESSING", key, usageJobSchedulingService::processDueBatches);
    }

    @Scheduled(fixedDelayString = "${talentprep.jobs.usage-reconciliation-interval-ms:60000}")
    public void reconcileUsageAndBatches() {
        String key = "usage-reconcile-" + MINUTE_BUCKET.format(Instant.now());
        jobService.runWithLease("USAGE_RECONCILIATION", key, usageJobSchedulingService::reconcileUsageAndBatches);
    }

    @Scheduled(fixedDelayString = "${talentprep.jobs.webhook-retry-interval-ms:60000}")
    public void retryFailedWebhooks() {
        String key = "webhook-" + MINUTE_BUCKET.format(Instant.now());
        jobService.runWithLease("WEBHOOK_RETRY_RECOVERY", key, webhookService::retryScheduledWebhooks);
    }

    @Scheduled(fixedDelayString = "${talentprep.jobs.reconciliation-interval-ms:300000}")
    public void reconcilePayments() {
        String key = "reconcile-" + Instant.now().truncatedTo(ChronoUnit.MINUTES);
        jobService.runWithLease("PAYMENT_RECONCILIATION", key, reconciliationService::reconcilePendingOrders);
    }

    @Scheduled(fixedDelayString = "${talentprep.jobs.stale-cleanup-interval-ms:300000}")
    public void cleanupStaleOrdersAndReservations() {
        String key = "cleanup-" + Instant.now().truncatedTo(ChronoUnit.MINUTES);
        jobService.runWithLease("STALE_CLEANUP", key, () ->
                reconciliationService.expireStaleCreatedOrders() + quotaService.releaseExpiredReservations());
    }

    @Scheduled(fixedDelayString = "${talentprep.jobs.subscription-expiry-interval-ms:900000}")
    public void expireSubscriptions() {
        String key = "expiry-" + Instant.now().truncatedTo(ChronoUnit.MINUTES);
        jobService.runWithLease("SUBSCRIPTION_EXPIRATION", key, subscriptionService::expireElapsedSubscriptions);
    }

    @Scheduled(cron = "0 15 0 * * *", zone = "UTC")
    public void aggregateDailyUsage() {
        LocalDate yesterday = LocalDate.now(ZoneOffset.UTC).minusDays(1);
        jobService.runWithLease("DAILY_USAGE_AGGREGATION", "daily-" + yesterday,
                () -> usageService.aggregateDailyUsage(yesterday));
    }

    private void safeRun(String jobName, String key, java.util.function.IntSupplier fn) {
        try {
            jobService.runWithLease(jobName, key, fn);
        } catch (Exception ex) {
            log.warn("[JOBS] Startup job {} skipped/failed: {}", jobName, ex.getMessage());
        }
    }
}
