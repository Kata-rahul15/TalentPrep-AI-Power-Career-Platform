package com.example.api_gateway.controller;

import com.example.api_gateway.dto.ServiceWakeupStatusResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
public class HealthController {

    private final ServiceHealthService serviceHealthService;

    public HealthController(ServiceHealthService serviceHealthService) {
        this.serviceHealthService = serviceHealthService;
    }

    @GetMapping("/health")
    public String HealthCheck() {
        return "Service is Up and Running";
    }

    @GetMapping("/health/ready")
    public Mono<ServiceWakeupStatusResponse> readiness() {
        return serviceHealthService.getStatusSnapshot();
    }

    @PostMapping("/api/system/wakeup")
    public Mono<ResponseEntity<ServiceWakeupStatusResponse>> wakeup() {
        return serviceHealthService.startOrJoinWakeup()
                .map(status -> status.allReady()
                        ? ResponseEntity.ok(status)
                        : ResponseEntity.accepted().body(status));
    }

    @GetMapping("/api/system/wakeup/status")
    public Mono<ServiceWakeupStatusResponse> wakeupStatus() {
        return serviceHealthService.getStatusSnapshot();
    }
}
