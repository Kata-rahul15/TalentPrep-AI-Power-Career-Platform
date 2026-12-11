package com.talentprep.payment.provider.model;

import com.talentprep.payment.entity.enums.RefundStatus;

public record ProviderRefundResult(
        RefundStatus refundStatus,
        String providerRefundId,
        long refundedAmountMinor,
        String failureMessage
) {}
