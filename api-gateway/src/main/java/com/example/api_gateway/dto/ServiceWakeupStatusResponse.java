
package com.example.api_gateway.dto;

import java.util.Map;

/**
 * Aggregated wake-up and readiness status response returned by API Gateway.
 * Retains legacy top-level fields for backward compatibility.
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
        String paymentService,
        Map<String, ServiceStatusDto> services
) {
}
