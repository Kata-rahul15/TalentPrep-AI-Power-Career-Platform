package com.talentprep.payment.dto.response;

import com.talentprep.payment.entity.enums.PaymentMode;
import com.talentprep.payment.entity.enums.PaymentProvider;
import com.talentprep.payment.entity.enums.PaymentStatus;
import com.talentprep.payment.entity.enums.RefundStatus;

import java.time.Instant;
import java.util.UUID;

public record PaymentTransactionResponse(
        UUID transactionId,
        UUID paymentOrderId,
        UUID userId,
        PaymentProvider provider,
        String providerOrderId,
        String providerPaymentId,
        PaymentStatus status,
        RefundStatus refundStatus,
        long amountMinor,
        long refundedAmountMinor,
        String currency,
        PaymentMode paymentMode,
        String failureCode,
        String failureMessage,
        Instant paidAt,
        Instant createdAt
) {}
