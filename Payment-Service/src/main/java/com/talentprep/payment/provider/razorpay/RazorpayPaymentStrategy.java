package com.talentprep.payment.provider.razorpay;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import com.talentprep.payment.config.RazorpayProperties;
import com.talentprep.payment.entity.enums.PaymentMode;
import com.talentprep.payment.entity.enums.PaymentProvider;
import com.talentprep.payment.entity.enums.PaymentStatus;
import com.talentprep.payment.entity.enums.RefundStatus;
import com.talentprep.payment.exception.PaymentException;
import com.talentprep.payment.provider.PaymentProviderStrategy;
import com.talentprep.payment.provider.model.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
public class RazorpayPaymentStrategy implements PaymentProviderStrategy {

    private final RazorpayGatewayClient client;
    private final RazorpaySignatureVerifier signatureVerifier;
    private final RazorpayProperties properties;
    private final ObjectMapper objectMapper;

    public RazorpayPaymentStrategy(
            RazorpayGatewayClient client,
            RazorpaySignatureVerifier signatureVerifier,
            RazorpayProperties properties,
            ObjectMapper objectMapper) {
        this.client = client;
        this.signatureVerifier = signatureVerifier;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    public PaymentProvider getProvider() {
        return PaymentProvider.RAZORPAY;
    }

    @Override
    public PaymentMode getPaymentMode() {
        return properties.isTestMode() ? PaymentMode.TEST : PaymentMode.LIVE;
    }

    @Override
    public CreateProviderOrderResult createOrder(CreateProviderOrderCommand command) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("amount", command.amountMinor());
        body.put("currency", command.currency());
        body.put("receipt", command.receipt());
        body.put("notes", Map.of(
                "internalOrderId", command.internalOrderId().toString(),
                "userId", command.userId().toString(),
                "planCode", command.planCode().name(),
                "paymentMode", getPaymentMode().name()
        ));

        Map<String, Object> response = client.createOrder(body);
        String providerOrderId = asString(response != null ? response.get("id") : null);
        if (providerOrderId == null || providerOrderId.isBlank()) {
            throw new PaymentException(HttpStatus.BAD_GATEWAY, "RAZORPAY_INVALID_RESPONSE",
                    "Razorpay order creation did not return an order ID.");
        }

        Map<String, Object> checkout = new LinkedHashMap<>();
        checkout.put("keyId", properties.getKeyId());
        checkout.put("providerOrderId", providerOrderId);
        checkout.put("amountMinor", command.amountMinor());
        checkout.put("currency", command.currency());
        checkout.put("testMode", properties.isTestMode());
        checkout.put("paymentMode", getPaymentMode().name());

        return new CreateProviderOrderResult(
                PaymentProvider.RAZORPAY,
                getPaymentMode(),
                providerOrderId,
                command.amountMinor(),
                command.currency(),
                checkout
        );
    }

    @Override
    public Optional<CreateProviderOrderResult> findOrderByReceipt(
            String receipt, long expectedAmountMinor, String expectedCurrency) {
        if (receipt == null || receipt.isBlank()) {
            return Optional.empty();
        }
        Map<String, Object> collection = client.fetchOrdersByReceipt(receipt.trim());
        List<Map<String, Object>> items = client.extractItems(collection);
        for (Map<String, Object> item : items) {
            if (!receipt.trim().equals(asString(item.get("receipt")))) {
                continue;
            }
            String providerOrderId = asString(item.get("id"));
            long amount = asLong(item.get("amount"), expectedAmountMinor);
            String currency = firstNonBlank(asString(item.get("currency")), expectedCurrency);
            if (providerOrderId == null || providerOrderId.isBlank()
                    || amount != expectedAmountMinor
                    || !expectedCurrency.equalsIgnoreCase(currency)) {
                continue;
            }
            Map<String, Object> checkout = new LinkedHashMap<>();
            checkout.put("keyId", properties.getKeyId());
            checkout.put("providerOrderId", providerOrderId);
            checkout.put("amountMinor", amount);
            checkout.put("currency", currency);
            checkout.put("testMode", properties.isTestMode());
            checkout.put("paymentMode", getPaymentMode().name());
            return Optional.of(new CreateProviderOrderResult(
                    PaymentProvider.RAZORPAY,
                    getPaymentMode(),
                    providerOrderId,
                    amount,
                    currency,
                    checkout
            ));
        }
        return Optional.empty();
    }

    @Override
    public ProviderVerificationResult verifyCheckout(VerifyCheckoutCommand command) {
        boolean sigValid = signatureVerifier.verifyCheckoutSignature(
                command.providerOrderId(),
                command.providerPaymentId(),
                command.signature(),
                properties.getKeySecret()
        );
        if (!sigValid) {
            return new ProviderVerificationResult(
                    false,
                    PaymentStatus.FAILED,
                    command.providerOrderId(),
                    command.providerPaymentId(),
                    0L,
                    command.expectedCurrency(),
                    "INVALID_SIGNATURE",
                    "Razorpay checkout signature verification failed.",
                    null
            );
        }

        Map<String, Object> payment = client.fetchPayment(command.providerPaymentId());
        return mapProviderPayment(payment, command.providerOrderId(), command.expectedAmountMinor(), command.expectedCurrency(), true);
    }

    @Override
    public ProviderVerificationResult fetchOrderPaymentStatus(String providerOrderId, long expectedAmountMinor, String expectedCurrency) {
        Map<String, Object> paymentsCollection = client.fetchOrderPayments(providerOrderId);
        List<Map<String, Object>> items = client.extractItems(paymentsCollection);
        if (items.isEmpty()) {
            return new ProviderVerificationResult(
                    true, PaymentStatus.PENDING, providerOrderId, null, 0L,
                    expectedCurrency, null, "No payment attempts recorded yet at Razorpay.", null);
        }

        Map<String, Object> selected = items.stream()
                .filter(p -> "captured".equalsIgnoreCase(asString(p.get("status"))))
                .findFirst()
                .or(() -> items.stream()
                        .filter(p -> {
                            String st = asString(p.get("status"));
                            return "authorized".equalsIgnoreCase(st) || "created".equalsIgnoreCase(st);
                        })
                        .findFirst())
                .orElse(items.get(0));
        return mapProviderPayment(selected, providerOrderId, expectedAmountMinor, expectedCurrency, true);
    }

    @Override
    public ProviderRefundResult refundPayment(ProviderRefundCommand command) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("amount", command.refundAmountMinor());
        if (command.reason() != null && !command.reason().isBlank()) {
            payload.put("notes", Map.of("reason", command.reason()));
        }

        Map<String, Object> response = client.refundPayment(command.providerPaymentId(), payload);
        String refundId = asString(response != null ? response.get("id") : null);
        String status = asString(response != null ? response.get("status") : null);
        long amount = asLong(response != null ? response.get("amount") : null, command.refundAmountMinor());

        RefundStatus mapped = "processed".equalsIgnoreCase(status)
                ? RefundStatus.REFUNDED
                : ("failed".equalsIgnoreCase(status) ? RefundStatus.REFUND_FAILED : RefundStatus.REFUND_PENDING);

        return new ProviderRefundResult(mapped, refundId, amount, null);
    }

    @Override
    public ParsedWebhookEvent verifyAndParseWebhook(String rawPayload, String signatureHeader, String eventIdHeader) {
        boolean sigValid = signatureVerifier.verifyWebhookSignature(rawPayload, signatureHeader, properties.getWebhookSecret());
        if (!sigValid) {
            return new ParsedWebhookEvent(false, eventIdHeader, "INVALID", null, null, null,
                    null, null, null, null, "INVALID_WEBHOOK_SIGNATURE", "Invalid Razorpay webhook signature", Instant.now());
        }

        try {
            Map<String, Object> root = objectMapper.readValue(rawPayload, new TypeReference<>() {});
            String eventType = asString(root.get("event"));
            long createdAtEpoch = asLong(root.get("created_at"), Instant.now().getEpochSecond());
            Instant occurredAt = Instant.ofEpochSecond(createdAtEpoch);

            Map<String, Object> payloadMap = asMap(root.get("payload"));
            Map<String, Object> paymentEntity = asMap(asMap(payloadMap.get("payment")).get("entity"));
            Map<String, Object> orderEntity = asMap(asMap(payloadMap.get("order")).get("entity"));
            Map<String, Object> refundEntity = asMap(asMap(payloadMap.get("refund")).get("entity"));

            String orderId = firstNonBlank(asString(paymentEntity.get("order_id")), asString(orderEntity.get("id")));
            String paymentId = firstNonBlank(asString(paymentEntity.get("id")), asString(refundEntity.get("payment_id")));
            String refundId = asString(refundEntity.get("id"));
            Long amountMinor = paymentEntity.containsKey("amount")
                    ? asLong(paymentEntity.get("amount"), 0L)
                    : (orderEntity.containsKey("amount") ? asLong(orderEntity.get("amount"), 0L) : null);
            String currency = firstNonBlank(asString(paymentEntity.get("currency")), asString(orderEntity.get("currency")));
            String errorCode = asString(paymentEntity.get("error_code"));
            String errorDescription = asString(paymentEntity.get("error_description"));

            String eventId = firstNonBlank(eventIdHeader,
                    signatureVerifier.sha256Hex(rawPayload));

            PaymentStatus targetPaymentStatus = null;
            RefundStatus targetRefundStatus = null;

            if ("payment.captured".equalsIgnoreCase(eventType) || "order.paid".equalsIgnoreCase(eventType)) {
                targetPaymentStatus = PaymentStatus.SUCCEEDED;
            } else if ("payment.authorized".equalsIgnoreCase(eventType)) {
                targetPaymentStatus = PaymentStatus.PROCESSING;
            } else if ("payment.failed".equalsIgnoreCase(eventType)) {
                targetPaymentStatus = PaymentStatus.FAILED;
            } else if ("refund.processed".equalsIgnoreCase(eventType)) {
                targetRefundStatus = RefundStatus.REFUNDED;
                amountMinor = refundEntity.containsKey("amount") ? asLong(refundEntity.get("amount"), 0L) : amountMinor;
            } else if ("refund.failed".equalsIgnoreCase(eventType)) {
                targetRefundStatus = RefundStatus.REFUND_FAILED;
            } else if ("refund.created".equalsIgnoreCase(eventType)) {
                targetRefundStatus = RefundStatus.REFUND_PENDING;
            }

            return new ParsedWebhookEvent(
                    true,
                    eventId,
                    eventType != null ? eventType : "unknown",
                    orderId,
                    paymentId,
                    refundId,
                    targetPaymentStatus,
                    targetRefundStatus,
                    amountMinor,
                    currency,
                    errorCode,
                    errorDescription,
                    occurredAt
            );
        } catch (Exception ex) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "INVALID_WEBHOOK_PAYLOAD",
                    "Unable to parse Razorpay webhook payload.", ex);
        }
    }

    private ProviderVerificationResult mapProviderPayment(
            Map<String, Object> payment,
            String expectedOrderId,
            long expectedAmountMinor,
            String expectedCurrency,
            boolean sigValid) {
        if (payment == null) {
            return new ProviderVerificationResult(sigValid, PaymentStatus.PENDING, expectedOrderId, null,
                    0L, expectedCurrency, null, "Payment details not returned by Razorpay.", null);
        }

        String paymentId = asString(payment.get("id"));
        String orderId = firstNonBlank(asString(payment.get("order_id")), expectedOrderId);
        String status = asString(payment.get("status"));
        long amount = asLong(payment.get("amount"), 0L);
        String currency = firstNonBlank(asString(payment.get("currency")), expectedCurrency);
        String errorCode = asString(payment.get("error_code"));
        String errorDesc = asString(payment.get("error_description"));

        if (!expectedOrderId.equals(orderId)) {
            return new ProviderVerificationResult(false, PaymentStatus.FAILED, orderId, paymentId, amount, currency,
                    "ORDER_MISMATCH", "Razorpay payment belongs to a different order.", null);
        }

        if (amount != expectedAmountMinor || !expectedCurrency.equalsIgnoreCase(currency)) {
            return new ProviderVerificationResult(false, PaymentStatus.FAILED, orderId, paymentId, amount, currency,
                    "AMOUNT_OR_CURRENCY_MISMATCH",
                    "Captured amount or currency does not match local order.", null);
        }

        PaymentStatus mappedStatus;
        Instant paidAt = null;
        if ("captured".equalsIgnoreCase(status)) {
            mappedStatus = PaymentStatus.SUCCEEDED;
            paidAt = Instant.now();
        } else if ("authorized".equalsIgnoreCase(status) || "created".equalsIgnoreCase(status)) {
            mappedStatus = PaymentStatus.PROCESSING;
        } else if ("failed".equalsIgnoreCase(status)) {
            mappedStatus = PaymentStatus.FAILED;
        } else {
            mappedStatus = PaymentStatus.PENDING;
        }

        return new ProviderVerificationResult(sigValid, mappedStatus, orderId, paymentId, amount, currency,
                errorCode, errorDesc, paidAt);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object obj) {
        if (obj instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        return Map.of();
    }

    private String asString(Object obj) {
        return obj == null ? null : String.valueOf(obj);
    }

    private long asLong(Object obj, long fallback) {
        if (obj instanceof Number num) return num.longValue();
        if (obj instanceof String s && !s.isBlank()) {
            try { return Long.parseLong(s); } catch (NumberFormatException ignored) {}
        }
        return fallback;
    }

    private String firstNonBlank(String a, String b) {
        if (a != null && !a.isBlank()) return a;
        return (b != null && !b.isBlank()) ? b : null;
    }
}
