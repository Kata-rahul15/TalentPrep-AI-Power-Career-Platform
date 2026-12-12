package com.talentprep.payment.job;

import com.talentprep.payment.service.*;
import jakarta.annotation.PreDestroy;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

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

    private final ExecutorService startupRecoveryExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "payment-startup-recovery");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean startupRecoveryInProgress = new AtomicBoolean(false);
    private final AtomicBoolean startupRecoveryCompleted = new AtomicBoolean(false);
    private volatile Instant recoveryCompletedAt;
    private volatile String lastRecoveryWarning;
    private volatile CompletableFuture<Void> recoveryFuture;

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
        if (!startupRecoveryInProgress.compareAndSet(false, true)) {
            return;
        }
        startupRecoveryCompleted.set(false);
        log.info("[JOBS] Scheduling asynchronous startup recovery sweep...");
        recoveryFuture = CompletableFuture.runAsync(this::executeStartupRecoverySweep, startupRecoveryExecutor);
    }

    void executeStartupRecoverySweep() {
        long startNanos = System.nanoTime();
        lastRecoveryWarning = null;
        try {
            log.info("[JOBS] Running startup recovery sweep...");
            String minuteKey = "startup-" + Instant.now().truncatedTo(ChronoUnit.MINUTES);
            safeRun("STARTUP_OUTBOX_RECOVERY", minuteKey, outboxService::deliverPendingBatch);
            safeRun("STARTUP_USAGE_BATCH_RECOVERY", minuteKey,
                    () -> usageJobSchedulingService.reconcileUsageAndBatches() + usageJobSchedulingService.processDueBatches());
            safeRun("STARTUP_EXPIRATION_SWEEP", minuteKey, subscriptionService::expireElapsedSubscriptions);
            safeRun("STARTUP_WEBHOOK_RECOVERY", minuteKey, webhookService::retryScheduledWebhooks);
            safeRun("STARTUP_PAYMENT_RECONCILIATION", minuteKey, reconciliationService::reconcilePendingOrders);
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            log.info("[JOBS] Startup recovery sweep completed in {} ms", elapsedMs);
        } finally {
            recoveryCompletedAt = Instant.now();
            startupRecoveryCompleted.set(true);
            startupRecoveryInProgress.set(false);
        }
    }

    @Scheduled(fixedDelayString = "${talentprep.jobs.outbox-interval-ms:10000}")
    public void deliverOutboxEvents() {
        if (startupRecoveryInProgress.get()) {
            return;
        }
        String key = "outbox-" + Instant.now().truncatedTo(ChronoUnit.SECONDS).getEpochSecond() / 10;
        jobService.runWithLease("OUTBOX_DELIVERY", key, outboxService::deliverPendingBatch);
    }

    @Scheduled(fixedDelayString = "${talentprep.jobs.usage-batch-schedule-interval-ms:15000}")
    public void scheduleUsageBatches() {
        if (startupRecoveryInProgress.get()) {
            return;
        }
        String key = "usage-sched-" + Instant.now().truncatedTo(ChronoUnit.SECONDS).getEpochSecond() / 15;
        jobService.runWithLease("USAGE_BATCH_SCHEDULING", key, usageJobSchedulingService::createAndScheduleBatches);
    }

    @Scheduled(fixedDelayString = "${talentprep.jobs.usage-batch-process-interval-ms:10000}")
    public void processUsageBatches() {
        if (startupRecoveryInProgress.get()) {
            return;
        }
        String key = "usage-proc-" + Instant.now().truncatedTo(ChronoUnit.SECONDS).getEpochSecond() / 10;
        jobService.runWithLease("USAGE_BATCH_PROCESSING", key, usageJobSchedulingService::processDueBatches);
    }

    @Scheduled(fixedDelayString = "${talentprep.jobs.usage-reconciliation-interval-ms:60000}")
    public void reconcileUsageAndBatches() {
        if (startupRecoveryInProgress.get()) {
            return;
        }
        String key = "usage-reconcile-" + MINUTE_BUCKET.format(Instant.now());
        jobService.runWithLease("USAGE_RECONCILIATION", key, usageJobSchedulingService::reconcileUsageAndBatches);
    }

    @Scheduled(fixedDelayString = "${talentprep.jobs.webhook-retry-interval-ms:60000}")
    public void retryFailedWebhooks() {
        if (startupRecoveryInProgress.get()) {
            return;
        }
        String key = "webhook-" + MINUTE_BUCKET.format(Instant.now());
        jobService.runWithLease("WEBHOOK_RETRY_RECOVERY", key, webhookService::retryScheduledWebhooks);
    }

    @Scheduled(fixedDelayString = "${talentprep.jobs.reconciliation-interval-ms:300000}")
    public void reconcilePayments() {
        if (startupRecoveryInProgress.get()) {
            return;
        }
        String key = "reconcile-" + Instant.now().truncatedTo(ChronoUnit.MINUTES);
        jobService.runWithLease("PAYMENT_RECONCILIATION", key, reconciliationService::reconcilePendingOrders);
    }

    @Scheduled(fixedDelayString = "${talentprep.jobs.stale-cleanup-interval-ms:300000}")
    public void cleanupStaleOrdersAndReservations() {
        if (startupRecoveryInProgress.get()) {
            return;
        }
        String key = "cleanup-" + Instant.now().truncatedTo(ChronoUnit.MINUTES);
        jobService.runWithLease("STALE_CLEANUP", key, () ->
                reconciliationService.expireStaleCreatedOrders() + quotaService.releaseExpiredReservations());
    }

    @Scheduled(fixedDelayString = "${talentprep.jobs.subscription-expiry-interval-ms:900000}")
    public void expireSubscriptions() {
        if (startupRecoveryInProgress.get()) {
            return;
        }
        String key = "expiry-" + Instant.now().truncatedTo(ChronoUnit.MINUTES);
        jobService.runWithLease("SUBSCRIPTION_EXPIRATION", key, subscriptionService::expireElapsedSubscriptions);
    }

    @Scheduled(cron = "0 15 0 * * *", zone = "UTC")
    public void aggregateDailyUsage() {
        if (startupRecoveryInProgress.get()) {
            return;
        }
        LocalDate yesterday = LocalDate.now(ZoneOffset.UTC).minusDays(1);
        jobService.runWithLease("DAILY_USAGE_AGGREGATION", "daily-" + yesterday,
                () -> usageService.aggregateDailyUsage(yesterday));
    }

    public boolean isStartupRecoveryInProgress() {
        return startupRecoveryInProgress.get();
    }

    public boolean isStartupRecoveryCompleted() {
        return startupRecoveryCompleted.get();
    }

    public Instant getRecoveryCompletedAt() {
        return recoveryCompletedAt;
    }

    public String getLastRecoveryWarning() {
        return lastRecoveryWarning;
    }

    CompletableFuture<Void> getRecoveryFuture() {
        return recoveryFuture;
    }

    @PreDestroy
    public void shutdownRecoveryExecutor() {
        startupRecoveryExecutor.shutdownNow();
    }

    private void safeRun(String jobName, String key, java.util.function.IntSupplier fn) {
        try {
            jobService.runWithLease(jobName, key, fn);
        } catch (Exception ex) {
            lastRecoveryWarning = jobName + ": " + ex.getMessage();
            log.warn("[JOBS] Startup job {} skipped/failed: {}", jobName, ex.getMessage());
        }
    }
}
