package com.talentprep.payment.dto.internal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record BatchUsageRequest(
        @NotEmpty @Valid List<IngestUsageRequest> records
) {}
