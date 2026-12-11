package com.talentprep.payment.dto.response;

import com.talentprep.payment.entity.enums.FeatureKey;

import java.time.Instant;

public record QuotaStatusItem(
        FeatureKey featureKey,
        int limit,
        int reserved,
        int consumed,
        int remaining,
        Instant periodStart,
        Instant periodEnd
) {}
