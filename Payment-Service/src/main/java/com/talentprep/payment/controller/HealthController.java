package com.talentprep.payment.controller;

import com.talentprep.payment.job.BillingScheduledJobs;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class HealthController {

    private final ObjectProvider<BillingScheduledJobs> scheduledJobsProvider;

    public HealthController(ObjectProvider<BillingScheduledJobs> scheduledJobsProvider) {
        this.scheduledJobsProvider = scheduledJobsProvider;
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        return ResponseEntity.ok(Map.of("status", "UP", "service", "payment-service"));
    }

    @GetMapping("/health/ready")
    public ResponseEntity<Map<String, Object>> ready() {
        BillingScheduledJobs jobs = scheduledJobsProvider.getIfAvailable();
        if (jobs != null && !jobs.isStartupRecoveryCompleted()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
                    "status", "OUT_OF_SERVICE",
                    "service", "payment-service",
                    "startupRecovery", jobs.isStartupRecoveryInProgress() ? "RECOVERING" : "PENDING"
            ));
        }
        return ResponseEntity.ok(Map.of(
                "status", "UP",
                "service", "payment-service",
                "startupRecovery", jobs != null ? "COMPLETED" : "DISABLED"
        ));
    }
}
