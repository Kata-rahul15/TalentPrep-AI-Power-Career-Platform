package com.talentprep.payment.dto.response;

import com.talentprep.payment.entity.enums.PaymentMode;
import com.talentprep.payment.entity.enums.PaymentStatus;
import com.talentprep.payment.entity.enums.PlanCode;

import java.time.Instant;
import java.util.UUID;

public record PaymentVerificationResponse(
        UUID paymentOrderId,
        UUID transactionId,
        PaymentStatus status,
        PaymentMode paymentMode,
        PlanCode planCode,
        boolean entitlementGranted,
        Instant subscriptionExpiresAt,
        String message
) {}
