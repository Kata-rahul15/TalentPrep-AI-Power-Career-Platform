package com.talentprep.payment.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.UUID;

public record RefundRequest(
        @NotNull UUID paymentTransactionId,
        @Positive Long amountMinor,
        @NotBlank String reason
) {}
