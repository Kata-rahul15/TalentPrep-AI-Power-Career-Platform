package com.talentprep.payment.dto.request;

import com.talentprep.payment.entity.enums.PaymentProvider;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record VerifyPaymentRequest(
        @NotNull UUID paymentOrderId,
        PaymentProvider provider,
        @NotBlank String providerOrderId,
        @NotBlank String providerPaymentId,
        @NotBlank String signature
) {}
