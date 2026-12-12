package com.talentprep.payment.job;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Exposes startup recovery sweep status to Actuator readiness probes.
 * Reports OUT_OF_SERVICE until the asynchronous startup recovery sweep finishes
 * (or UP immediately when scheduled jobs are disabled), while keeping liveness UP.
 */
@Component("startupRecovery")
public class StartupRecoveryHealthIndicator implements HealthIndicator {

    private final ObjectProvider<BillingScheduledJobs> scheduledJobsProvider;

    public StartupRecoveryHealthIndicator(ObjectProvider<BillingScheduledJobs> scheduledJobsProvider) {
        this.scheduledJobsProvider = scheduledJobsProvider;
    }

    @Override
    public Health health() {
        BillingScheduledJobs jobs = scheduledJobsProvider.getIfAvailable();
        if (jobs == null) {
            return Health.up().withDetail("state", "DISABLED").build();
        }
        if (!jobs.isStartupRecoveryCompleted()) {
            return Health.outOfService()
                    .withDetail("state", jobs.isStartupRecoveryInProgress() ? "RECOVERING" : "PENDING")
                    .build();
        }
        Health.Builder builder = Health.up().withDetail("state", "COMPLETED");
        Instant completedAt = jobs.getRecoveryCompletedAt();
        if (completedAt != null) {
            builder.withDetail("completedAt", completedAt.toString());
        }
        String warning = jobs.getLastRecoveryWarning();
        if (warning != null && !warning.isBlank()) {
            builder.withDetail("lastWarning", warning);
        }
        return builder.build();
    }
}
