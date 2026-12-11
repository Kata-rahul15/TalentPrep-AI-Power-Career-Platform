package com.talentprep.payment.provider.dummy;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import com.talentprep.payment.entity.enums.PaymentMode;
import com.talentprep.payment.entity.enums.PaymentProvider;
import com.talentprep.payment.entity.enums.PaymentStatus;
import com.talentprep.payment.entity.enums.RefundStatus;
import com.talentprep.payment.exception.PaymentException;
import com.talentprep.payment.provider.PaymentProviderStrategy;
import com.talentprep.payment.provider.model.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
@Profile({"local", "test"})
public class DummyPaymentStrategy implements PaymentProviderStrategy {

    private final ObjectMapper objectMapper;
    private final Map<String, CreateProviderOrderResult> receiptOrders = new ConcurrentHashMap<>();

    public DummyPaymentStrategy(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public PaymentProvider getProvider() {
        return PaymentProvider.DUMMY;
    }

    @Override
    public PaymentMode getPaymentMode() {
        return PaymentMode.DUMMY;
    }

    @Override
    public CreateProviderOrderResult createOrder(CreateProviderOrderCommand command) {
        if (command.idempotencyKey() != null && command.idempotencyKey().contains("unavailable")) {
            throw new PaymentException(HttpStatus.SERVICE_UNAVAILABLE, "PROVIDER_UNAVAILABLE",
                    "Simulated dummy provider outage.");
        }
        String orderId = "order_dummy_" + UUID.randomUUID().toString().substring(0, 12);
        CreateProviderOrderResult result = new CreateProviderOrderResult(
                PaymentProvider.DUMMY,
                PaymentMode.DUMMY,
                orderId,
                command.amountMinor(),
                command.currency(),
                Map.of(
                        "keyId", "dummy_public_key",
                        "providerOrderId", orderId,
                        "amountMinor", command.amountMinor(),
                        "currency", command.currency(),
                        "testMode", true,
                        "paymentMode", PaymentMode.DUMMY.name()
                )
        );
        if (command.receipt() != null && !command.receipt().isBlank()) {
            receiptOrders.put(command.receipt(), result);
        }
        if (command.idempotencyKey() != null && command.idempotencyKey().contains("timeout_once")) {
            // Simulate timeout after provider order creation; receipt lookup recovers it without creating another order.
            throw new PaymentException(HttpStatus.SERVICE_UNAVAILABLE, "PROVIDER_UNAVAILABLE",
                    "Simulated timeout after dummy provider order creation.");
        }
        return result;
    }

    @Override
    public Optional<CreateProviderOrderResult> findOrderByReceipt(
            String receipt, long expectedAmountMinor, String expectedCurrency) {
        if (receipt == null) return Optional.empty();
        CreateProviderOrderResult existing = receiptOrders.get(receipt);
        if (existing != null && existing.amountMinor() == expectedAmountMinor
                && expectedCurrency.equalsIgnoreCase(existing.currency())) {
            return Optional.of(existing);
        }
        return Optional.empty();
    }

    @Override
    public ProviderVerificationResult verifyCheckout(VerifyCheckoutCommand command) {
        String sig = command.signature() == null ? "" : command.signature();
        if ("invalid_sig".equalsIgnoreCase(sig)) {
            return new ProviderVerificationResult(false, PaymentStatus.FAILED,
                    command.providerOrderId(), command.providerPaymentId(), 0L, command.expectedCurrency(),
                    "INVALID_SIGNATURE", "Simulated invalid signature.", null);
        }
        String payId = command.providerPaymentId() != null ? command.providerPaymentId()
                : "pay_dummy_" + UUID.randomUUID().toString().substring(0, 10);
        if (payId.contains("fail")) {
            return new ProviderVerificationResult(true, PaymentStatus.FAILED,
                    command.providerOrderId(), payId, 0L, command.expectedCurrency(),
                    "CARD_DECLINED", "Simulated failed dummy payment.", null);
        }
        if (payId.contains("pending")) {
            return new ProviderVerificationResult(true, PaymentStatus.PENDING,
                    command.providerOrderId(), payId, 0L, command.expectedCurrency(),
                    null, "Simulated pending payment.", null);
        }
        return new ProviderVerificationResult(true, PaymentStatus.SUCCEEDED,
                command.providerOrderId(), payId, command.expectedAmountMinor(), command.expectedCurrency(),
                null, null, Instant.now());
    }

    @Override
    public ProviderVerificationResult fetchOrderPaymentStatus(String providerOrderId, long expectedAmountMinor, String expectedCurrency) {
        if (providerOrderId != null && providerOrderId.contains("fail")) {
            return new ProviderVerificationResult(true, PaymentStatus.FAILED, providerOrderId,
                    "pay_dummy_failed_" + providerOrderId, 0L, expectedCurrency, "RECONCILED_FAILED", "Dummy failed on reconciliation", null);
        }
        if (providerOrderId != null && providerOrderId.contains("processing")) {
            return new ProviderVerificationResult(true, PaymentStatus.PROCESSING, providerOrderId,
                    "pay_dummy_auth_" + providerOrderId, expectedAmountMinor, expectedCurrency, null, "Payment authorized at provider", null);
        }
        if (providerOrderId != null && (providerOrderId.contains("succeed") || providerOrderId.contains("paid") || providerOrderId.contains("reconcile_ok"))) {
            return new ProviderVerificationResult(true, PaymentStatus.SUCCEEDED, providerOrderId,
                    "pay_dummy_reconciled_" + providerOrderId, expectedAmountMinor, expectedCurrency,
                    null, null, Instant.now());
        }
        return new ProviderVerificationResult(true, PaymentStatus.PENDING, providerOrderId,
                null, 0L, expectedCurrency, null, "No completed payment attempt recorded yet.", null);
    }

    @Override
    public ProviderRefundResult refundPayment(ProviderRefundCommand command) {
        if (command.providerPaymentId() != null && command.providerPaymentId().contains("refund_fail")) {
            return new ProviderRefundResult(RefundStatus.REFUND_FAILED, null, 0L, "Simulated refund failure");
        }
        return new ProviderRefundResult(RefundStatus.REFUNDED,
                "rfnd_dummy_" + UUID.randomUUID().toString().substring(0, 10),
                command.refundAmountMinor(), null);
    }

    @Override
    public ParsedWebhookEvent verifyAndParseWebhook(String rawPayload, String signatureHeader, String eventIdHeader) {
        if ("invalid".equalsIgnoreCase(signatureHeader)) {
            return new ParsedWebhookEvent(false, eventIdHeader, "INVALID", null, null, null,
                    null, null, null, null, "INVALID_SIGNATURE", "Invalid dummy webhook signature", Instant.now());
        }
        try {
            Map<String, Object> map = objectMapper.readValue(rawPayload, new TypeReference<>() {});
            String eventType = String.valueOf(map.getOrDefault("event", "payment.captured"));
            String orderId = (String) map.get("providerOrderId");
            String paymentId = (String) map.get("providerPaymentId");
            Long amountMinor = map.get("amountMinor") instanceof Number n ? n.longValue() : null;
            String currency = (String) map.getOrDefault("currency", "INR");
            PaymentStatus status = "payment.failed".equalsIgnoreCase(eventType) ? PaymentStatus.FAILED : PaymentStatus.SUCCEEDED;
            return new ParsedWebhookEvent(true,
                    eventIdHeader != null ? eventIdHeader : UUID.randomUUID().toString(),
                    eventType, orderId, paymentId, null, status, null, amountMinor, currency, null, null, Instant.now());
        } catch (Exception ex) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "INVALID_WEBHOOK_PAYLOAD", "Invalid JSON payload", ex);
        }
    }
}
