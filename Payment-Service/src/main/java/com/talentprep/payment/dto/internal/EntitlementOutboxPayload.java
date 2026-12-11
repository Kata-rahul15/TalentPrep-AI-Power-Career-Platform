package com.talentprep.payment.dto.internal;

import com.talentprep.payment.entity.enums.PlanCode;
import com.talentprep.payment.entity.enums.SubscriptionSource;
import com.talentprep.payment.entity.enums.SubscriptionStatus;

import java.time.Instant;
import java.util.UUID;

public record EntitlementOutboxPayload(
        String eventId,
        UUID userId,
        String eventType,
        UUID subscriptionId,
        PlanCode planCode,
        SubscriptionStatus status,
        SubscriptionSource source,
        long entitlementVersion,
        Instant effectiveAt,
        Instant expiresAt,
        String correlationId
) {}
