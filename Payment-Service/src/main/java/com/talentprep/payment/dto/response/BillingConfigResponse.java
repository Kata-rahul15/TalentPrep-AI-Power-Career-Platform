package com.talentprep.payment.dto.response;

import com.talentprep.payment.entity.enums.PaymentMode;
import com.talentprep.payment.entity.enums.PaymentProvider;

public record BillingConfigResponse(
        PaymentProvider defaultProvider,
        boolean razorpayEnabled,
        boolean testMode,
        PaymentMode paymentMode,
        String razorpayKeyId,
        boolean dummyProviderEnabled,
        String publicTestingNotice
) {}
