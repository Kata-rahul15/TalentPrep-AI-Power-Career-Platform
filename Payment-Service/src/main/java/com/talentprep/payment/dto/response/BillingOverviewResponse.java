package com.talentprep.payment.dto.response;

import com.talentprep.payment.entity.enums.PlanCode;
import com.talentprep.payment.entity.enums.SubscriptionSource;
import com.talentprep.payment.entity.enums.SubscriptionStatus;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record BillingOverviewResponse(
        UUID userId,
        PlanCode planCode,
        String planName,
        SubscriptionStatus subscriptionStatus,
        SubscriptionSource source,
        long entitlementVersion,
        Instant currentPeriodStart,
        Instant currentPeriodEnd,
        boolean testMode,
        Map<String, Object> featureLimits,
        List<QuotaStatusItem> quotas
) {}
