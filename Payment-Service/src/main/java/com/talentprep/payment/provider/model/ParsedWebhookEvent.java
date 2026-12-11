package com.talentprep.payment.provider.model;

import com.talentprep.payment.entity.enums.PaymentStatus;
import com.talentprep.payment.entity.enums.RefundStatus;

import java.time.Instant;

public record ParsedWebhookEvent(
        boolean signatureValid,
        String providerEventId,
        String eventType,
        String providerOrderId,
        String providerPaymentId,
        String providerRefundId,
        PaymentStatus targetPaymentStatus,
        RefundStatus targetRefundStatus,
        Long amountMinor,
        String currency,
        String failureCode,
        String failureMessage,
        Instant occurredAt
) {}
