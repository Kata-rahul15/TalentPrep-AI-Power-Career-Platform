package com.talentprep.payment.provider.model;

import com.talentprep.payment.entity.enums.PaymentMode;
import com.talentprep.payment.entity.enums.PaymentProvider;

import java.util.Map;

public record CreateProviderOrderResult(
        PaymentProvider provider,
        PaymentMode paymentMode,
        String providerOrderId,
        long amountMinor,
        String currency,
        Map<String, Object> checkoutConfig
) {}
