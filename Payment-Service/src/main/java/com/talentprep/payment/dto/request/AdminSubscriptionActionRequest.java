package com.talentprep.payment.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

public record AdminSubscriptionActionRequest(
        @Min(1) @Max(365) Integer extendDays,
        @NotBlank String reason
) {}
