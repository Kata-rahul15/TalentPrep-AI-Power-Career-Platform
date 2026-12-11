package com.talentprep.payment.dto.internal;

import com.talentprep.payment.entity.enums.FeatureKey;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record ReserveQuotaRequest(
        @NotNull UUID userId,
        @NotNull FeatureKey featureKey,
        @NotBlank String idempotencyKey,
        String resourceReferenceId,
        Integer ttlMinutes
) {
    public ReserveQuotaRequest(
            UUID userId,
            FeatureKey featureKey,
            String idempotencyKey,
            String resourceReferenceId) {
        this(userId, featureKey, idempotencyKey, resourceReferenceId, null);
    }
}
