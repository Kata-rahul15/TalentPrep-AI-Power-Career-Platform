package com.talentprep.interview.billing;

import com.talentprep.interview.exception.QuotaExceededException;
import com.talentprep.interview.exception.QuotaServiceUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class InterviewPaymentClient {

    private static final Logger log = LoggerFactory.getLogger(InterviewPaymentClient.class);
    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE = new ParameterizedTypeReference<>() {};

    private final InterviewBillingProperties properties;
    private final RestClient restClient;

    public InterviewPaymentClient(InterviewBillingProperties properties) {
        this.properties = properties;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.getConnectTimeoutMs());
        factory.setReadTimeout(properties.getReadTimeoutMs());
        this.restClient = RestClient.builder()
                .baseUrl(properties.getPaymentServiceUrl())
                .requestFactory(factory)
                .build();
    }

    public boolean isRemoteQuotaEnabled() {
        return properties.isRemoteQuotaEnforced();
    }

    public UUID reserveInterviewQuota(UUID userId, String idempotencyKey) {
        if (!isRemoteQuotaEnabled()) return null;
        if (properties.getInternalToken() == null || properties.getInternalToken().isBlank()) {
            log.error("[BILLING] remoteQuotaEnforced=true but PAYMENT_INTERNAL_SERVICE_TOKEN is blank; failing closed.");
            throw new QuotaServiceUnavailableException(
                    "Billing service credentials are not configured; unable to verify interview quota.");
        }
        try {
            Map<String, Object> resp = restClient.post()
                    .uri("/internal/payments/quotas/reserve")
                    .header("X-Internal-Service-Name", "interview-service")
                    .header("X-Internal-Service-Token", properties.getInternalToken().trim())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "userId", userId,
                            "featureKey", "INTERVIEW_SESSION",
                            "idempotencyKey", idempotencyKey,
                            "ttlMinutes", 1440
                    ))
                    .retrieve()
                    .body(MAP_TYPE);
            if (resp != null && resp.get("reservationId") != null) {
                UUID reservationId = UUID.fromString(String.valueOf(resp.get("reservationId")));
                log.info("[QUOTA_RESERVE] userId={} feature=INTERVIEW_SESSION reservationId={} remaining={}",
                        userId, reservationId, resp.get("remaining"));
                return reservationId;
            }
            throw new QuotaServiceUnavailableException("Payment-Service returned an invalid quota reservation response.");
        } catch (HttpClientErrorException.TooManyRequests ex) {
            throw new QuotaExceededException("Monthly interview session quota exceeded. Please upgrade your plan.");
        } catch (QuotaExceededException | QuotaServiceUnavailableException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("[BILLING] Payment-Service unreachable for interview quota reserve (failing closed): {}", ex.getMessage());
            throw new QuotaServiceUnavailableException(
                    "Unable to verify subscription quota right now. Please try again shortly.", ex);
        }
    }

    public boolean consumeInterviewQuota(UUID reservationId, UUID sessionId) {
        if (reservationId == null || !isRemoteQuotaEnabled()) return true;
        if (properties.getInternalToken() == null || properties.getInternalToken().isBlank()) {
            log.warn("[BILLING] Cannot consume interview reservation {}: PAYMENT_INTERNAL_SERVICE_TOKEN is blank.", reservationId);
            return false;
        }
        try {
            var response = restClient.post()
                    .uri("/internal/payments/quotas/consume")
                    .header("X-Internal-Service-Name", "interview-service")
                    .header("X-Internal-Service-Token", properties.getInternalToken().trim())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "reservationId", reservationId,
                            "resourceReferenceId", sessionId != null ? sessionId.toString() : ""
                    ))
                    .retrieve()
                    .toEntity(MAP_TYPE);
            boolean ok = response.getStatusCode().is2xxSuccessful();
            if (ok && response.getBody() != null) {
                log.info("[QUOTA_CONSUME] reservationId={} sessionId={} remaining={}",
                        reservationId, sessionId, response.getBody().get("remaining"));
            }
            return ok;
        } catch (Exception ex) {
            log.warn("[BILLING] Failed consuming interview reservation {}: {}", reservationId, ex.getMessage());
            return false;
        }
    }

    public boolean releaseInterviewQuota(UUID reservationId, String reason) {
        if (reservationId == null || !isRemoteQuotaEnabled()) return true;
        if (properties.getInternalToken() == null || properties.getInternalToken().isBlank()) {
            log.warn("[BILLING] Cannot release interview reservation {}: PAYMENT_INTERNAL_SERVICE_TOKEN is blank.", reservationId);
            return false;
        }
        try {
            var response = restClient.post()
                    .uri("/internal/payments/quotas/release")
                    .header("X-Internal-Service-Name", "interview-service")
                    .header("X-Internal-Service-Token", properties.getInternalToken().trim())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "reservationId", reservationId,
                            "failureReason", reason != null ? reason : "Session cancelled or failed"
                    ))
                    .retrieve()
                    .toBodilessEntity();
            boolean ok = response.getStatusCode().is2xxSuccessful();
            if (ok) {
                log.info("[QUOTA_RELEASE] reservationId={} reason={}", reservationId, reason);
            }
            return ok;
        } catch (Exception ex) {
            log.warn("[BILLING] Failed releasing interview reservation {}: {}", reservationId, ex.getMessage());
            return false;
        }
    }

    public Map<String, Object> fetchEntitlement(UUID userId) {
        if (!isRemoteQuotaEnabled() || properties.getInternalToken() == null || properties.getInternalToken().isBlank()) {
            return null;
        }
        try {
            return restClient.get()
                    .uri("/internal/payments/entitlements/{userId}", userId)
                    .header("X-Internal-Service-Name", "interview-service")
                    .header("X-Internal-Service-Token", properties.getInternalToken().trim())
                    .retrieve()
                    .body(MAP_TYPE);
        } catch (Exception ex) {
            log.warn("[BILLING] Could not fetch entitlement from Payment-Service: {}", ex.getMessage());
            return null;
        }
    }

    public void pushUsageBatch(List<Map<String, Object>> records) {
        if (records == null || records.isEmpty()) return;
        if (properties.getInternalToken() == null || properties.getInternalToken().isBlank()) {
            throw new IllegalStateException("PAYMENT_INTERNAL_SERVICE_TOKEN is not configured.");
        }
        var response = restClient.post()
                .uri("/internal/payments/usage/batch")
                .header("X-Internal-Service-Name", "interview-service")
                .header("X-Internal-Service-Token", properties.getInternalToken().trim())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("records", records))
                .retrieve()
                .toEntity(MAP_TYPE);
        if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
            throw new IllegalStateException("Payment-Service did not acknowledge usage batch persistence.");
        }
        log.info("[AI_USAGE_DELIVERY] Payment-Service acknowledged batch size={} acceptedCount={} duplicateCount={}",
                records.size(), response.getBody().get("acceptedCount"), response.getBody().get("duplicateCount"));
    }
}
