package com.talentprep.payment.dto.response;

import com.talentprep.payment.entity.enums.PlanCode;

import java.util.Map;
import java.util.UUID;

public record PlanResponse(
        UUID id,
        PlanCode planCode,
        String name,
        String description,
        long amountMinor,
        String currency,
        String billingInterval,
        int durationDays,
        Map<String, Object> featureLimits,
        boolean active
) {}
