package com.talentprep.payment.dto.request;

import com.talentprep.payment.entity.enums.PaymentProvider;
import com.talentprep.payment.entity.enums.PlanCode;
import jakarta.validation.constraints.NotNull;

public record CreatePaymentOrderRequest(
        @NotNull PlanCode planCode,
        PaymentProvider provider
) {}
