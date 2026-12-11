package com.talentprep.payment.dto.internal;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record FinalizeQuotaRequest(
        @NotNull UUID reservationId,
        String resourceReferenceId,
        String failureReason
) {}
