package com.Resume.Ai.billing;

import com.Resume.Ai.exception.QuotaExceededException;
import com.Resume.Ai.exception.QuotaServiceUnavailableException;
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
public class PaymentBillingClient {

    private static final Logger log = LoggerFactory.getLogger(PaymentBillingClient.class);
    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE = new ParameterizedTypeReference<>() {};

    private final ResumeBillingProperties properties;
    private final RestClient restClient;

    public PaymentBillingClient(ResumeBillingProperties properties) {
        this.properties = properties;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.getConnectTimeoutMs());
        factory.setReadTimeout(properties.getReadTimeoutMs());
        this.restClient = RestClient.builder()
                .baseUrl(properties.getPaymentServiceUrl())
                .requestFactory(factory)
                .build();
    }

    public UUID reserveResumeQuota(UUID userId, String idempotencyKey) {
        if (!properties.isQuotaEnforced()) {
            return null;
        }
        if (properties.getInternalToken() == null || properties.getInternalToken().isBlank()) {
            log.error("[BILLING] quotaEnforced=true but PAYMENT_INTERNAL_SERVICE_TOKEN is blank; failing closed.");
            throw new QuotaServiceUnavailableException(
                    "Billing service credentials are not configured; unable to verify resume quota.");
        }
        try {
            Map<String, Object> body = Map.of(
                    "userId", userId,
                    "featureKey", "RESUME_UPLOAD",
                    "idempotencyKey", idempotencyKey
            );
            Map<String, Object> resp = restClient.post()
                    .uri("/internal/payments/quotas/reserve")
                    .header("X-Internal-Service-Name", "resume-rag-service")
                    .header("X-Internal-Service-Token", properties.getInternalToken().trim())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(MAP_TYPE);
            if (resp != null && resp.get("reservationId") != null) {
                UUID reservationId = UUID.fromString(String.valueOf(resp.get("reservationId")));
                log.info("[QUOTA_RESERVE] userId={} feature=RESUME_UPLOAD reservationId={} remaining={}",
                        userId, reservationId, resp.get("remaining"));
                return reservationId;
            }
            throw new QuotaServiceUnavailableException("Payment-Service returned an invalid quota reservation response.");
        } catch (HttpClientErrorException.TooManyRequests ex) {
            throw new QuotaExceededException("Monthly resume upload quota exceeded. Please upgrade your plan to continue.");
        } catch (QuotaExceededException | QuotaServiceUnavailableException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("[BILLING] Failed contacting Payment-Service for quota reservation (failing closed): {}", ex.getMessage());
            throw new QuotaServiceUnavailableException(
                    "Unable to verify subscription quota right now. Please try again shortly.", ex);
        }
    }

    public boolean consumeResumeQuota(UUID reservationId, UUID resumeId) {
        if (reservationId == null) {
            return true;
        }
        if (properties.getInternalToken() == null || properties.getInternalToken().isBlank()) {
            log.warn("[BILLING] Cannot consume resume quota reservation {}: PAYMENT_INTERNAL_SERVICE_TOKEN is blank.", reservationId);
            return false;
        }
        try {
            var response = restClient.post()
                    .uri("/internal/payments/quotas/consume")
                    .header("X-Internal-Service-Name", "resume-rag-service")
                    .header("X-Internal-Service-Token", properties.getInternalToken().trim())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "reservationId", reservationId,
                            "resourceReferenceId", resumeId != null ? resumeId.toString() : ""
                    ))
                    .retrieve()
                    .toEntity(MAP_TYPE);
            boolean ok = response.getStatusCode().is2xxSuccessful();
            if (ok && response.getBody() != null) {
                log.info("[QUOTA_CONSUME] reservationId={} resumeId={} remaining={}",
                        reservationId, resumeId, response.getBody().get("remaining"));
            }
            return ok;
        } catch (Exception ex) {
            log.warn("[BILLING] Failed consuming resume quota reservation {} for resume {}: {}",
                    reservationId, resumeId, ex.getMessage());
            return false;
        }
    }

    public boolean releaseResumeQuota(UUID reservationId, String reason) {
        if (reservationId == null) {
            return true;
        }
        if (properties.getInternalToken() == null || properties.getInternalToken().isBlank()) {
            log.warn("[BILLING] Cannot release resume quota reservation {}: PAYMENT_INTERNAL_SERVICE_TOKEN is blank.", reservationId);
            return false;
        }
        try {
            var response = restClient.post()
                    .uri("/internal/payments/quotas/release")
                    .header("X-Internal-Service-Name", "resume-rag-service")
                    .header("X-Internal-Service-Token", properties.getInternalToken().trim())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "reservationId", reservationId,
                            "failureReason", reason != null ? reason : "Processing failed"
                    ))
                    .retrieve()
                    .toBodilessEntity();
            boolean ok = response.getStatusCode().is2xxSuccessful();
            if (ok) {
                log.info("[QUOTA_RELEASE] reservationId={} reason={}", reservationId, reason);
            }
            return ok;
        } catch (Exception ex) {
            log.warn("[BILLING] Failed releasing resume quota reservation {}: {}", reservationId, ex.getMessage());
            return false;
        }
    }

    public Map<String, Object> fetchEntitlement(UUID userId) {
        if (userId == null || properties.getInternalToken() == null || properties.getInternalToken().isBlank()) {
            return null;
        }
        try {
            return restClient.get()
                    .uri("/internal/payments/entitlements/{userId}", userId)
                    .header("X-Internal-Service-Name", "resume-rag-service")
                    .header("X-Internal-Service-Token", properties.getInternalToken().trim())
                    .retrieve()
                    .body(MAP_TYPE);
        } catch (Exception ex) {
            log.warn("[BILLING] Failed fetching entitlement for user {}: {}", userId, ex.getMessage());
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
                .header("X-Internal-Service-Name", "resume-rag-service")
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
