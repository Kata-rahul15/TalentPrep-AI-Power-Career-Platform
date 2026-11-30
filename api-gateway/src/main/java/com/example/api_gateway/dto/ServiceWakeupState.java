package com.example.api_gateway.dto;

/**
 * Independent readiness lifecycle states for each backend service coordinated by the Gateway.
 */
public enum ServiceWakeupState {
    NOT_STARTED,
    WAKING,
    READY,
    UNAVAILABLE
}
