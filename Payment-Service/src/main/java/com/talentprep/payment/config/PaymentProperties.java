package com.talentprep.payment.config;

import com.talentprep.payment.entity.enums.PaymentProvider;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;

@Configuration
@ConfigurationProperties(prefix = "talentprep.payment")
@Getter
@Setter
public class PaymentProperties {
    private PaymentProvider defaultProvider = PaymentProvider.RAZORPAY;
    private boolean allowDummyProvider = false;
    private int orderStaleMinutes = 30;
    private int reconciliationLookbackMinutes = 5;
    private BigDecimal usdToInrRate = new BigDecimal("85.00");
}
