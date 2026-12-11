package com.talentprep.payment.config;

import com.talentprep.payment.entity.enums.PaymentMode;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConfigurationProperties(prefix = "talentprep.razorpay")
@Getter
@Setter
public class RazorpayProperties {
    private boolean enabled = true;
    private PaymentMode mode = PaymentMode.TEST;
    private String baseUrl = "https://api.razorpay.com/v1";
    private String keyId = "";
    private String keySecret = "";
    private String webhookSecret = "";
    private int connectTimeoutMs = 5000;
    private int readTimeoutMs = 10000;
    private Retry retry = new Retry();

    @Getter
    @Setter
    public static class Retry {
        private int maxAttempts = 3;
        private long baseDelayMs = 200L;
        private long maxDelayMs = 2000L;
        private double jitterRatio = 0.5d;
    }

    public boolean isConfigured() {
        return enabled && keyId != null && !keyId.isBlank() && keySecret != null && !keySecret.isBlank();
    }

    public boolean isTestMode() {
        return mode == PaymentMode.TEST || (keyId != null && keyId.startsWith("rzp_test_"));
    }
}
