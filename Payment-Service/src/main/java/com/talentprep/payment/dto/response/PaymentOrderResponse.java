package com.talentprep.payment.dto.response;

import com.talentprep.payment.entity.enums.PaymentMode;
import com.talentprep.payment.entity.enums.PaymentProvider;
import com.talentprep.payment.entity.enums.PaymentStatus;
import com.talentprep.payment.entity.enums.PlanCode;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record PaymentOrderResponse(
        UUID paymentOrderId,
        PlanCode planCode,
        PaymentProvider provider,
        String providerOrderId,
        long amountMinor,
        String currency,
        PaymentMode paymentMode,
        boolean testMode,
        PaymentStatus status,
        Map<String, Object> checkout,
        Instant createdAt,
        Instant expiresAt
) {}
