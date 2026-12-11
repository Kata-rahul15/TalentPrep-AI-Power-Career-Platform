package com.example.api_gateway.filter;

import com.example.api_gateway.security.JwtUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpCookie;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.List;

@Component
public class JwtAuthenticationFilter implements GlobalFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);
    private static final AntPathMatcher pathMatcher = new AntPathMatcher();

    private static final String[] PUBLIC_PATHS = {
            "/api/auth/**",
            "/api/csrf",
            "/api/payments/plans",
            "/api/payments/config",
            "/api/payments/webhooks/**",
            "/api/billing/plans",
            "/api/billing/config",
            "/api/system/wakeup",
            "/api/system/wakeup/status",
            "/actuator/health",
            "/actuator/health/**",
            "/health",
            "/health/ready"
    };

    private static final String[] INTERNAL_BLOCKED_PATHS = {
            "/api/auth/internal/**",
            "/internal/**"
    };

    private static final String[] ADMIN_PATHS = {
            "/api/auth/admin/**",
            "/api/admin/**",
            "/api/payments/refunds"
    };

    private static final String[] IDENTITY_HEADERS = {
            "X-Authenticated-User-Id",
            "X-Authenticated-User-Email",
            "X-Authenticated-User-Role",
            "X-User-Id",
            "X-User-Email",
            "X-Authenticated-Token-Expires-At",
            "X-Internal-Service-Token",
            "X-Internal-Service-Name"
    };

    private final JwtUtil jwtUtil;

    public JwtAuthenticationFilter(JwtUtil jwtUtil) {
        this.jwtUtil = jwtUtil;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getURI().getPath();

        // Always remove identity and internal service headers supplied by the caller before making any trust decision.
        ServerHttpRequest sanitizedRequest = exchange.getRequest().mutate()
                .headers(headers -> {
                    for (String header : IDENTITY_HEADERS) {
                        headers.remove(header);
                    }
                })
                .build();
        ServerWebExchange sanitizedExchange = exchange.mutate().request(sanitizedRequest).build();

        if (exchange.getRequest().getMethod() == org.springframework.http.HttpMethod.OPTIONS) {
            return chain.filter(sanitizedExchange);
        }

        // Never expose service-to-service internal paths through the public Gateway.
        for (String internalPath : INTERNAL_BLOCKED_PATHS) {
            if (pathMatcher.match(internalPath, path)) {
                return handleForbidden(sanitizedExchange, "INTERNAL_ROUTE_FORBIDDEN",
                        "Internal service endpoints are not accessible via the API Gateway.");
            }
        }

        // Evaluate admin paths BEFORE PUBLIC_PATHS so /api/auth/admin/** never matches /api/auth/**.
        boolean requiresAdmin = isAdminPath(path);
        if (!requiresAdmin) {
            for (String publicPath : PUBLIC_PATHS) {
                if (pathMatcher.match(publicPath, path)) {
                    return chain.filter(sanitizedExchange);
                }
            }
        }

        // The same filter protects ordinary HTTP routes and the WebSocket HTTP handshake.
        String token = extractTokenFromCookie(sanitizedRequest);
        if (token == null || token.isBlank()) {
            log.debug("Protected request to {} is missing AccessToken cookie.", path);
            return handleUnauthorized(sanitizedExchange, "Authentication required");
        }

        return jwtUtil.validateToken(token)
                .flatMap(jwt -> {
                    String email = jwt.getSubject();
                    Object userIdClaim = jwt.getClaim("userId");
                    String userId = userIdClaim == null ? null : userIdClaim.toString();

                    // A valid signature alone is insufficient for TalentPrep: downstream services
                    // require a stable UUID and subject to establish resource ownership.
                    if (email == null || email.isBlank() || userId == null || userId.isBlank()) {
                        return handleUnauthorized(sanitizedExchange, "Token is missing required identity claims");
                    }
                    try {
                        java.util.UUID.fromString(userId);
                    } catch (IllegalArgumentException invalidUserId) {
                        return handleUnauthorized(sanitizedExchange, "Token contains an invalid user identity");
                    }

                    Object roleClaim = jwt.getClaim("role");
                    String role = roleClaim == null ? null : roleClaim.toString().trim();

                    if (requiresAdmin && !isAdminRole(role)) {
                        log.warn("Non-admin user {} attempted access to admin path {}", userId, path);
                        return handleForbidden(sanitizedExchange, "ADMIN_ACCESS_REQUIRED",
                                "Administrator privileges are required for this endpoint.");
                    }

                    log.debug("JWT validated for authenticated user id {}", userId);
                    ServerHttpRequest authenticatedRequest = sanitizedRequest.mutate()
                            .headers(headers -> {
                                headers.set("X-Authenticated-User-Id", userId);
                                headers.set("X-User-Id", userId);
                                headers.set("X-Authenticated-User-Email", email);
                                headers.set("X-User-Email", email);
                                if (role != null && !role.isBlank()) {
                                    headers.set("X-Authenticated-User-Role", role);
                                }
                                if (jwt.getExpiresAt() != null) {
                                    headers.set("X-Authenticated-Token-Expires-At",
                                            Long.toString(jwt.getExpiresAt().getEpochSecond()));
                                }
                            })
                            .build();
                    return chain.filter(sanitizedExchange.mutate().request(authenticatedRequest).build());
                })
                .onErrorResume(ex -> {
                    log.warn("JWT validation failed for path {}: {}", path, ex.getClass().getSimpleName());
                    if (ex instanceof com.example.api_gateway.security.TokenRevocationStoreUnavailableException) {
                        return handleServiceUnavailable(sanitizedExchange,
                                "Authentication revocation checks are temporarily unavailable");
                    }
                    if (ex instanceof com.example.api_gateway.security.UserRestrictedException) {
                        return handleForbidden(sanitizedExchange, "ACCOUNT_RESTRICTED",
                                "Account access has been restricted.");
                    }
                    return handleUnauthorized(sanitizedExchange, "Invalid, expired, or revoked token");
                });
    }

    private boolean isAdminPath(String path) {
        for (String adminPath : ADMIN_PATHS) {
            if (pathMatcher.match(adminPath, path)) {
                return true;
            }
        }
        return false;
    }

    private boolean isAdminRole(String role) {
        if (role == null || role.isBlank()) return false;
        String upper = role.trim().toUpperCase();
        return "ADMIN".equals(upper) || "ROLE_ADMIN".equals(upper);
    }

    private Mono<Void> handleForbidden(ServerWebExchange exchange, String errorCode, String message) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.FORBIDDEN);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        String jsonBody = String.format(
                "{\"status\":403,\"error\":\"Forbidden\",\"errorCode\":\"%s\",\"message\":\"%s\"}",
                errorCode, message);
        DataBuffer buffer = response.bufferFactory().wrap(jsonBody.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }

    private String extractTokenFromCookie(ServerHttpRequest request) {
        List<HttpCookie> cookies = request.getCookies().get("AccessToken");
        if (cookies == null || cookies.isEmpty()) {
            cookies = request.getCookies().get("accessToken");
        }
        if (cookies != null && !cookies.isEmpty()) {
            return cookies.get(0).getValue();
        }
        return null;
    }

    private Mono<Void> handleUnauthorized(ServerWebExchange exchange, String message) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.UNAUTHORIZED);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        String jsonBody = String.format("{\"status\":401,\"error\":\"Unauthorized\",\"message\":\"%s\"}", message);
        DataBuffer buffer = response.bufferFactory().wrap(jsonBody.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }


    private Mono<Void> handleServiceUnavailable(ServerWebExchange exchange, String message) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.SERVICE_UNAVAILABLE);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        String jsonBody = String.format("{\"status\":503,\"error\":\"Service Unavailable\",\"message\":\"%s\"}", message);
        DataBuffer buffer = response.bufferFactory().wrap(jsonBody.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }

    @Override
    public int getOrder() {
        return -100;
    }
}
