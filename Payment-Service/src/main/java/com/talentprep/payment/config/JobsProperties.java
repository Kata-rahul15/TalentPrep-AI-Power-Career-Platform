package com.talentprep.payment.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
@ConfigurationProperties(prefix = "talentprep.jobs")
@Getter
@Setter
public class JobsProperties {
    private String instanceId = "payment-instance";
    private int lockLeaseSeconds = 120;
    private int outboxBatchSize = 25;
    private int outboxMaxAttempts = 10;
    private int usageCostBatchSize = 100;
    private int usageBatchSize = 50;
    private int usageBatchMaxAttempts = 5;
    private long usageBatchRetryBaseSeconds = 15L;
    private long usageBatchRetryMaxSeconds = 300L;
    private int usageBatchConcurrency = 4;
    private List<String> allowedUsageSources = List.of("RESUME_RAG_SERVICE", "INTERVIEW_SERVICE");
    private int reconciliationBatchSize = 25;
    private int webhookMaxAttempts = 5;
    private long webhookRetryBaseSeconds = 30L;
    private long webhookRetryMaxSeconds = 600L;
    private long webhookProcessingLeaseSeconds = 120L;
    private boolean enabled = true;
}
