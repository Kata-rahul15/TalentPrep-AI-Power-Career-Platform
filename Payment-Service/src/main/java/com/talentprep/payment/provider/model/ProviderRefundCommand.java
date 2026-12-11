package com.talentprep.payment.provider.model;

import com.talentprep.payment.entity.enums.RefundStatus;

public record ProviderRefundCommand(
        String providerPaymentId,
        long refundAmountMinor,
        String reason
) {}
