package com.talentprep.payment.dto.request;

import com.talentprep.payment.entity.enums.PlanCode;
import com.talentprep.payment.entity.enums.SubscriptionSource;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record AdminSubscriptionGrantRequest(
        @NotNull UUID userId,
        @NotNull PlanCode planCode,
        @NotNull @Min(1) @Max(365) Integer durationDays,
        SubscriptionSource source,
        @NotBlank String reason
) {}
