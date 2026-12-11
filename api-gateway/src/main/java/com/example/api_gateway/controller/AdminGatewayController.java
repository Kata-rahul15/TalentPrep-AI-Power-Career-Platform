package com.example.api_gateway.controller;

import com.example.api_gateway.security.JwtUtil;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/services")
public class AdminGatewayController {

    private final ServiceHealthService serviceHealthService;
    private final JwtUtil jwtUtil;

    public AdminGatewayController(ServiceHealthService serviceHealthService, JwtUtil jwtUtil) {
        this.serviceHealthService = serviceHealthService;
        this.jwtUtil = jwtUtil;
    }

    @GetMapping("/health")
    public Mono<ResponseEntity<Map<String, Object>>> getPlatformServicesHealth(
            @RequestHeader(name = "X-Authenticated-User-Role", required = false) String role) {
        String normalized = role == null ? "" : role.trim().toUpperCase();
        if (!"ADMIN".equals(normalized) && !"ROLE_ADMIN".equals(normalized)) {
            return Mono.just(ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", "ADMIN_ACCESS_REQUIRED", "message", "Administrator role is required.")));
        }

        return Mono.zip(serviceHealthService.checkPlatformServicesHealth(), jwtUtil.isRedisHealthy())
                .map(tuple -> {
                    Map<String, Object> body = new LinkedHashMap<>();
                    body.put("checkedAt", Instant.now().toString());
                    body.put("redisUp", tuple.getT2());
                    body.put("services", tuple.getT1());
                    long upCount = tuple.getT1().stream()
                            .filter(s -> "UP".equals(s.get("status")))
                            .count();
                    body.put("healthyCount", upCount);
                    body.put("totalCount", tuple.getT1().size());
                    return ResponseEntity.ok(body);
                });
    }
}
