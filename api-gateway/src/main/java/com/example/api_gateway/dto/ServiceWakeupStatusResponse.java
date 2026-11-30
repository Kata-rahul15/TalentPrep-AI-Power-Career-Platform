package com.example.api_gateway.dto;

import java.util.Map;

/**
 * Aggregated wake-up and readiness status response returned by the API Gateway.
 * Retains legacy top-level fields for /health/ready backward compatibility alongside
 * per-service independent states.
 */
public record ServiceWakeupStatusResponse(
        String status,
        boolean ready,
        boolean allReady,
        boolean monitoringActive,
        long maxMonitoringSeconds,
        String gatewayService,
        String authService,
        String resumeService,
        String interviewService,
        Map<String, ServiceStatusDto> services
) {
}
