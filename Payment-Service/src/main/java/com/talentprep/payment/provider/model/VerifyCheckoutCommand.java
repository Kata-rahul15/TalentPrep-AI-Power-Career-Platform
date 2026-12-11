package com.talentprep.payment.provider.model;

import java.util.UUID;

public record VerifyCheckoutCommand(
        UUID internalOrderId,
        String providerOrderId,
        String providerPaymentId,
        String signature,
        long expectedAmountMinor,
        String expectedCurrency
) {}
