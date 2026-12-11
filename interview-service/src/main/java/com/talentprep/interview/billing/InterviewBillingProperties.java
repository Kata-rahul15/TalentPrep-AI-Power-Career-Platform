package com.talentprep.interview.billing;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConfigurationProperties(prefix = "talentprep.billing")
@Getter
@Setter
public class InterviewBillingProperties {
    private String paymentServiceUrl = "http://localhost:8084";
    private String internalToken = "";
    private boolean remoteQuotaEnforced = true;
    private boolean usageReportingEnabled = true;
    private int connectTimeoutMs = 3000;
    private int readTimeoutMs = 5000;
    private long usageFlushIntervalMs = 20000L;
    private int usageBatchSize = 50;
    private int usageMaxRetries = 10;
    private long usageRetryBaseDelaySeconds = 10L;
    private long usageRetryMaxDelaySeconds = 300L;
    private boolean costCalculationAsyncEnabled = true;
}
