package com.talentprep.payment.dto.internal;

import com.talentprep.payment.entity.enums.FeatureKey;
import com.talentprep.payment.entity.enums.PlanCode;
import com.talentprep.payment.entity.enums.QuotaReservationStatus;

import java.time.Instant;
import java.util.UUID;

public record QuotaReservationResponse(
        UUID reservationId,
        UUID userId,
        FeatureKey featureKey,
        PlanCode planCode,
        QuotaReservationStatus status,
        int limit,
        int reserved,
        int consumed,
        int remaining,
        Instant periodEnd
) {}
