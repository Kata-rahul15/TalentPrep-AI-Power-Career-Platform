package com.talentprep.payment.dto.internal;

public record UsageIngestionResponse(
        int acceptedCount,
        int duplicateCount
) {}
