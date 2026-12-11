package com.talentprep.interview.billing;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Configuration
@ConfigurationProperties(prefix = "talentprep.ai.pricing")
@Getter
@Setter
public class InterviewAiPricingProperties {

    private String defaultCurrency = "USD";
    private String pricingVersion = "v1-2026-12";
    private List<ModelRate> models = new ArrayList<>();

    @Getter
    @Setter
    public static class ModelRate {
        private String provider;
        private String model;
        private BigDecimal inputRatePerMillion;
        private BigDecimal outputRatePerMillion;
        private BigDecimal cachedInputRatePerMillion = BigDecimal.ZERO;
        private BigDecimal otherTokenRatePerMillion = BigDecimal.ZERO;
        private String currency = "USD";
        private String pricingVersion;
        private Instant effectiveDate = Instant.parse("2026-01-01T00:00:00Z");
        private boolean active = true;
    }
}
