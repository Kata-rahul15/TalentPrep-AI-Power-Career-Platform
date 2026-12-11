package com.talentprep.payment.provider.razorpay;

import com.talentprep.payment.config.RazorpayProperties;
import com.talentprep.payment.exception.PaymentException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

@Component
public class RazorpayGatewayClient {

    private static final Logger log = LoggerFactory.getLogger(RazorpayGatewayClient.class);
    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE = new ParameterizedTypeReference<>() {};

    private final RestClient restClient;
    private final RazorpayProperties properties;

    public RazorpayGatewayClient(
            @Qualifier("razorpayRestClient") RestClient restClient,
            RazorpayProperties properties) {
        this.restClient = restClient;
        this.properties = properties;
    }

    public Map<String, Object> createOrder(Map<String, Object> payload) {
        ensureConfigured();
        String receipt = payload != null && payload.get("receipt") != null ? String.valueOf(payload.get("receipt")) : null;
        return executeOrderCreateWithReconciliation(receipt, () -> restClient.post()
                .uri("/orders")
                .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
                .contentType(MediaType.APPLICATION_JSON)
                .body(payload)
                .retrieve()
                .body(MAP_TYPE));
    }

    public Map<String, Object> fetchOrdersByReceipt(String receipt) {
        ensureConfigured();
        return executeWithRetry("fetchOrdersByReceipt", () -> restClient.get()
                .uri(uriBuilder -> uriBuilder.path("/orders").queryParam("receipt", receipt).build())
                .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
                .retrieve()
                .body(MAP_TYPE));
    }

    public Map<String, Object> fetchPayment(String paymentId) {
        ensureConfigured();
        return executeWithRetry("fetchPayment", () -> restClient.get()
                .uri("/payments/{id}", paymentId)
                .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
                .retrieve()
                .body(MAP_TYPE));
    }

    public Map<String, Object> fetchOrderPayments(String orderId) {
        ensureConfigured();
        return executeWithRetry("fetchOrderPayments", () -> restClient.get()
                .uri("/orders/{id}/payments", orderId)
                .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
                .retrieve()
                .body(MAP_TYPE));
    }

    public Map<String, Object> refundPayment(String paymentId, Map<String, Object> payload) {
        ensureConfigured();
        // Refunds are NOT blindly retried if uncertain; execute once or let reconciliation handle it.
        try {
            return restClient.post()
                    .uri("/payments/{id}/refund", paymentId)
                    .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .body(MAP_TYPE);
        } catch (HttpStatusCodeException ex) {
            throw translateHttpException("refundPayment", ex);
        } catch (RestClientException ex) {
            throw new PaymentException(HttpStatus.BAD_GATEWAY, "PROVIDER_UNAVAILABLE",
                    "Razorpay could not be reached for refund.", ex);
        }
    }

    private Map<String, Object> executeOrderCreateWithReconciliation(String receipt, Supplier<Map<String, Object>> action) {
        int maxAttempts = Math.max(1, properties.getRetry().getMaxAttempts());
        long baseDelayMs = Math.max(50L, properties.getRetry().getBaseDelayMs());
        long maxDelayMs = Math.max(baseDelayMs, properties.getRetry().getMaxDelayMs());

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                return action.get();
            } catch (HttpStatusCodeException ex) {
                int code = ex.getStatusCode().value();
                boolean transientStatus = code == 408 || code == 429 || code >= 500;
                if (!transientStatus) {
                    throw translateHttpException("createOrder", ex);
                }
                if ((code == 502 || code == 504) && receipt != null && !receipt.isBlank()) {
                    Map<String, Object> existing = tryFindOrderByReceipt(receipt);
                    if (existing != null) {
                        log.info("[RAZORPAY] Recovered existing order for receipt={} after HTTP {}", receipt, code);
                        return existing;
                    }
                }
                if (attempt == maxAttempts) {
                    throw translateHttpException("createOrder", ex);
                }
                log.warn("[RAZORPAY] Transient HTTP {} on createOrder, attempt {}/{}", code, attempt, maxAttempts);
            } catch (RestClientException ex) {
                // Network/read timeout: reconcile by receipt before deciding whether to retry POST /orders.
                if (receipt != null && !receipt.isBlank()) {
                    Map<String, Object> existing = tryFindOrderByReceipt(receipt);
                    if (existing != null) {
                        log.info("[RAZORPAY] Reconciled timed-out createOrder via receipt={} without creating duplicate order", receipt);
                        return existing;
                    }
                }
                if (attempt == maxAttempts) {
                    throw new PaymentException(HttpStatus.SERVICE_UNAVAILABLE, "PROVIDER_UNAVAILABLE",
                            "Razorpay service is temporarily unavailable.", ex);
                }
                log.warn("[RAZORPAY] Network/timeout on createOrder, attempt {}/{}: {}", attempt, maxAttempts, ex.getMessage());
            }
            sleepWithJitter(Math.min(maxDelayMs, baseDelayMs * (1L << (attempt - 1))));
        }
        throw new PaymentException(HttpStatus.SERVICE_UNAVAILABLE, "PROVIDER_UNAVAILABLE",
                "Razorpay service is temporarily unavailable.");
    }

    private Map<String, Object> tryFindOrderByReceipt(String receipt) {
        try {
            Map<String, Object> collection = fetchOrdersByReceipt(receipt);
            List<Map<String, Object>> items = extractItems(collection);
            for (Map<String, Object> item : items) {
                if (receipt.equals(item.get("receipt"))) {
                    return item;
                }
            }
        } catch (Exception ex) {
            log.debug("[RAZORPAY] Receipt lookup failed for receipt={}: {}", receipt, ex.getMessage());
        }
        return null;
    }

    private <T> T executeWithRetry(String operation, Supplier<T> action) {
        int maxAttempts = Math.max(1, properties.getRetry().getMaxAttempts());
        long baseDelayMs = Math.max(50L, properties.getRetry().getBaseDelayMs());
        long maxDelayMs = Math.max(baseDelayMs, properties.getRetry().getMaxDelayMs());

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                return action.get();
            } catch (HttpStatusCodeException ex) {
                int code = ex.getStatusCode().value();
                boolean transientStatus = code == 408 || code == 429 || code >= 500;
                if (!transientStatus || attempt == maxAttempts) {
                    throw translateHttpException(operation, ex);
                }
                log.warn("[RAZORPAY] Transient HTTP {} on {}, attempt {}/{}", code, operation, attempt, maxAttempts);
            } catch (RestClientException ex) {
                if (attempt == maxAttempts) {
                    throw new PaymentException(HttpStatus.SERVICE_UNAVAILABLE, "PROVIDER_UNAVAILABLE",
                            "Razorpay service is temporarily unavailable.", ex);
                }
                log.warn("[RAZORPAY] Network error on {}, attempt {}/{}: {}", operation, attempt, maxAttempts, ex.getMessage());
            }
            sleepWithJitter(Math.min(maxDelayMs, baseDelayMs * (1L << (attempt - 1))));
        }
        throw new PaymentException(HttpStatus.SERVICE_UNAVAILABLE, "PROVIDER_UNAVAILABLE",
                "Razorpay service is temporarily unavailable.");
    }

    private PaymentException translateHttpException(String operation, HttpStatusCodeException ex) {
        int code = ex.getStatusCode().value();
        HttpStatus mapped = code >= 500 || code == 429 ? HttpStatus.BAD_GATEWAY : HttpStatus.BAD_REQUEST;
        log.warn("[RAZORPAY] {} failed with status={}", operation, code);
        return new PaymentException(mapped, "RAZORPAY_API_ERROR",
                "Razorpay request failed with status " + code + ".");
    }

    private void ensureConfigured() {
        if (!properties.isConfigured()) {
            throw new PaymentException(HttpStatus.SERVICE_UNAVAILABLE, "PROVIDER_NOT_CONFIGURED",
                    "Razorpay credentials are not configured on the backend.");
        }
    }

    private String basicAuthHeader() {
        String raw = properties.getKeyId().trim() + ":" + properties.getKeySecret().trim();
        return "Basic " + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private void sleepWithJitter(long baseMs) {
        long jitter = ThreadLocalRandom.current().nextLong(0, Math.max(50L, baseMs / 2));
        try {
            Thread.sleep(baseMs + jitter);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> extractItems(Map<String, Object> collection) {
        if (collection == null) return List.of();
        Object items = collection.get("items");
        if (items instanceof List<?> list) {
            return (List<Map<String, Object>>) list;
        }
        return List.of();
    }
}
