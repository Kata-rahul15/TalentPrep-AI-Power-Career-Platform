package com.talentprep.payment.provider.model;

import com.talentprep.payment.entity.enums.PaymentStatus;

import java.time.Instant;

public record ProviderVerificationResult(
        boolean signatureValid,
        PaymentStatus status,
        String providerOrderId,
        String providerPaymentId,
        long capturedAmountMinor,
        String currency,
        String failureCode,
        String failureMessage,
        Instant paidAt
) {}
