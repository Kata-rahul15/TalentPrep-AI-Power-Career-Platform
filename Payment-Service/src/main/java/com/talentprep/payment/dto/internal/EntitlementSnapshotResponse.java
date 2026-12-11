package com.talentprep.payment.dto.internal;

import com.talentprep.payment.dto.response.QuotaStatusItem;
import com.talentprep.payment.entity.enums.PlanCode;
import com.talentprep.payment.entity.enums.SubscriptionSource;
import com.talentprep.payment.entity.enums.SubscriptionStatus;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record EntitlementSnapshotResponse(
        UUID userId,
        PlanCode planCode,
        SubscriptionSource source,
        SubscriptionStatus status,
        long entitlementVersion,
        Map<String, Object> featureLimits,
        Instant effectiveAt,
        Instant expiresAt,
        List<QuotaStatusItem> quotas
) {
    public EntitlementSnapshotResponse(
            UUID userId,
            PlanCode planCode,
            SubscriptionSource source,
            SubscriptionStatus status,
            long entitlementVersion,
            Map<String, Object> featureLimits,
            Instant effectiveAt,
            Instant expiresAt) {
        this(userId, planCode, source, status, entitlementVersion, featureLimits, effectiveAt, expiresAt, List.of());
    }
}
