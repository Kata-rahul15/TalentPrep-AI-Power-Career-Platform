package com.talentprep.payment.client;

import com.talentprep.payment.dto.internal.EntitlementOutboxPayload;
import com.talentprep.payment.dto.internal.UsageSyncOutboxPayload;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Component
public class AuthServiceInternalClient {

    private static final Logger log = LoggerFactory.getLogger(AuthServiceInternalClient.class);
    private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST_MAP_TYPE =
            new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE =
            new ParameterizedTypeReference<>() {};

    private final RestClient restClient;
    private final String internalToken;

    public AuthServiceInternalClient(
            @Qualifier("authServiceRestClient") RestClient restClient,
            @Value("${talentprep.auth-service.internal-token:}") String internalToken) {
        this.restClient = restClient;
        this.internalToken = internalToken == null ? "" : internalToken.trim();
    }

    public void syncEntitlement(EntitlementOutboxPayload payload) {
        if (internalToken.isBlank()) {
            throw new IllegalStateException("AUTH_INTERNAL_SERVICE_TOKEN is not configured for outbox delivery.");
        }
        restClient.post()
                .uri("/api/auth/internal/entitlements/sync")
                .header("X-Internal-Service-Name", "payment-service")
                .header("X-Internal-Service-Token", internalToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(payload)
                .retrieve()
                .toBodilessEntity();
    }

    public void syncUsage(UsageSyncOutboxPayload payload) {
        if (internalToken.isBlank()) {
            throw new IllegalStateException("AUTH_INTERNAL_SERVICE_TOKEN is not configured for usage sync delivery.");
        }
        restClient.post()
                .uri("/api/auth/internal/usage/sync")
                .header("X-Internal-Service-Name", "payment-service")
                .header("X-Internal-Service-Token", internalToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(payload)
                .retrieve()
                .toBodilessEntity();
    }

    public List<Map<String, Object>> searchUsers(String query) {
        if (internalToken.isBlank()) {
            log.debug("AUTH_INTERNAL_SERVICE_TOKEN not configured; returning empty Auth user directory.");
            return List.of();
        }
        try {
            List<Map<String, Object>> result = restClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/api/auth/internal/users")
                            .queryParam("query", query == null ? "" : query)
                            .build())
                    .header("X-Internal-Service-Name", "payment-service")
                    .header("X-Internal-Service-Token", internalToken)
                    .retrieve()
                    .body(LIST_MAP_TYPE);
            return result != null ? result : List.of();
        } catch (Exception ex) {
            log.warn("[AUTH_CLIENT] Failed to query Auth Service user directory: {}", ex.getMessage());
            return List.of();
        }
    }

    public Optional<Map<String, Object>> getUserById(UUID userId) {
        if (internalToken.isBlank() || userId == null) {
            return Optional.empty();
        }
        try {
            Map<String, Object> result = restClient.get()
                    .uri("/api/auth/internal/users/{userId}", userId.toString())
                    .header("X-Internal-Service-Name", "payment-service")
                    .header("X-Internal-Service-Token", internalToken)
                    .retrieve()
                    .body(MAP_TYPE);
            return Optional.ofNullable(result);
        } catch (Exception ex) {
            log.debug("[AUTH_CLIENT] Failed to fetch Auth user {}: {}", userId, ex.getMessage());
            return Optional.empty();
        }
    }

    public Map<String, Object> getAuthStats() {
        if (internalToken.isBlank()) {
            return Map.of();
        }
        try {
            Map<String, Object> result = restClient.get()
                    .uri("/api/auth/internal/stats")
                    .header("X-Internal-Service-Name", "payment-service")
                    .header("X-Internal-Service-Token", internalToken)
                    .retrieve()
                    .body(MAP_TYPE);
            return result != null ? result : Map.of();
        } catch (Exception ex) {
            log.debug("[AUTH_CLIENT] Failed to fetch Auth stats: {}", ex.getMessage());
            return Map.of();
        }
    }

    public void updateRegistrationEnabled(boolean enabled) {
        if (internalToken.isBlank()) {
            return;
        }
        try {
            restClient.put()
                    .uri("/api/auth/internal/settings/registration")
                    .header("X-Internal-Service-Name", "payment-service")
                    .header("X-Internal-Service-Token", internalToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("enabled", enabled))
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            log.warn("[AUTH_CLIENT] Failed to update registration toggle in Auth Service: {}", ex.getMessage());
        }
    }
}
