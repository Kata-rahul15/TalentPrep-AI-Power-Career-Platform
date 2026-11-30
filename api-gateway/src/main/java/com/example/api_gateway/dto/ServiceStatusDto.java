package com.example.api_gateway.dto;

import java.time.Instant;

/**
 * Immutable status snapshot for a single coordinated microservice.
 */
public record ServiceStatusDto(
        ServiceWakeupState state,
        int attempts,
        Instant startedAt,
        Instant lastCheckedAt,
        Instant readyAt,
        String error
) {
}
