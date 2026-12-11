package com.talentprep.payment.provider.model;

import com.talentprep.payment.entity.enums.PlanCode;
import java.util.UUID;

public record CreateProviderOrderCommand(
        UUID internalOrderId,
        UUID userId,
        PlanCode planCode,
        long amountMinor,
        String currency,
        String receipt,
        String idempotencyKey
) {}
