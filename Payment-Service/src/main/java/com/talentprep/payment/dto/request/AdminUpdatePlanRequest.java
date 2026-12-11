package com.talentprep.payment.dto.request;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.Map;

public record AdminUpdatePlanRequest(
        @NotBlank String name,
        String description,
        @NotNull @Min(0) Long amountMinor,
        @NotNull @Min(1) Integer durationDays,
        @NotNull Map<String, Object> featureLimits,
        @NotNull Boolean active
) {}
