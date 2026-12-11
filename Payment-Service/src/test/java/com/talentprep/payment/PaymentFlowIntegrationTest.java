package com.talentprep.payment;

import com.talentprep.payment.config.PaymentProperties;
import com.talentprep.payment.dto.request.CreatePaymentOrderRequest;
import com.talentprep.payment.dto.request.RefundRequest;
import com.talentprep.payment.dto.request.VerifyPaymentRequest;
import com.talentprep.payment.dto.response.PaymentOrderResponse;
import com.talentprep.payment.dto.response.PaymentTransactionResponse;
import com.talentprep.payment.dto.response.PaymentVerificationResponse;
import com.talentprep.payment.entity.enums.*;
import com.talentprep.payment.exception.PaymentException;
import com.talentprep.payment.provider.PaymentProviderFactory;
import com.talentprep.payment.provider.razorpay.RazorpaySignatureVerifier;
import com.talentprep.payment.service.PaymentService;
import com.talentprep.payment.service.PaymentWebhookService;
import com.talentprep.payment.service.SubscriptionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class PaymentFlowIntegrationTest {

    @Autowired private PaymentService paymentService;
    @Autowired private PaymentWebhookService webhookService;
    @Autowired private SubscriptionService subscriptionService;
    @Autowired private RazorpaySignatureVerifier signatureVerifier;
    @Autowired private PaymentProviderFactory providerFactory;

    @Test
    void razorpaySignatureVerificationWorksInConstantTime() {
        String orderId = "order_Rzp123";
        String paymentId = "pay_Rzp456";
        String secret = "rzp_test_unit_secret";
        String validSig = signatureVerifier.hmacSha256Hex(orderId + "|" + paymentId, secret);

        assertThat(signatureVerifier.verifyCheckoutSignature(orderId, paymentId, validSig, secret)).isTrue();
        assertThat(signatureVerifier.verifyCheckoutSignature(orderId, paymentId, validSig + "0", secret)).isFalse();

        String rawBody = "{\"event\":\"payment.captured\"}";
        String webhookSig = signatureVerifier.hmacSha256Hex(rawBody, "whsec_123");
        assertThat(signatureVerifier.verifyWebhookSignature(rawBody, webhookSig, "whsec_123")).isTrue();
        assertThat(signatureVerifier.verifyWebhookSignature(rawBody + " ", webhookSig, "whsec_123")).isFalse();
    }

    @Test
    void createVerifyIdempotencyAndRefundLifecycle() {
        UUID userId = UUID.randomUUID();
        String idempKey = "order-" + UUID.randomUUID();

        // 1. Create order idempotently
        PaymentOrderResponse first = paymentService.createOrder(
                userId, "user@talentprep.io", new CreatePaymentOrderRequest(PlanCode.PRO, PaymentProvider.DUMMY), idempKey);
        PaymentOrderResponse repeat = paymentService.createOrder(
                userId, "user@talentprep.io", new CreatePaymentOrderRequest(PlanCode.PRO, PaymentProvider.DUMMY), idempKey);
        assertThat(repeat.paymentOrderId()).isEqualTo(first.paymentOrderId());
        assertThat(first.amountMinor()).isEqualTo(49900L);
        assertThat(first.testMode()).isTrue();

        // 2. Conflicting idempotency key throws 409
        assertThatThrownBy(() -> paymentService.createOrder(
                userId, "user@talentprep.io", new CreatePaymentOrderRequest(PlanCode.PRO_PLUS, PaymentProvider.DUMMY), idempKey))
                .isInstanceOf(PaymentException.class)
                .extracting(e -> ((PaymentException) e).getStatus().value())
                .isEqualTo(409);

        // 3. Invalid signature rejected
        assertThatThrownBy(() -> paymentService.verifyPayment(userId, new VerifyPaymentRequest(
                first.paymentOrderId(), PaymentProvider.DUMMY, first.providerOrderId(), "pay_123", "invalid_sig")))
                .isInstanceOf(PaymentException.class);

        // 4. Valid verification activates subscription
        PaymentVerificationResponse verified = paymentService.verifyPayment(userId, new VerifyPaymentRequest(
                first.paymentOrderId(), PaymentProvider.DUMMY, first.providerOrderId(), "pay_ok_123", "valid_sig"));
        assertThat(verified.status()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(verified.entitlementGranted()).isTrue();
        assertThat(subscriptionService.getEffectiveEntitlement(userId).planCode()).isEqualTo(PlanCode.PRO);

        // 5. Duplicate verification is idempotent
        PaymentVerificationResponse repeatVerify = paymentService.verifyPayment(userId, new VerifyPaymentRequest(
                first.paymentOrderId(), PaymentProvider.DUMMY, first.providerOrderId(), "pay_ok_123", "valid_sig"));
        assertThat(repeatVerify.status()).isEqualTo(PaymentStatus.SUCCEEDED);

        // 6. Full refund revokes active subscription back to FREE
        PaymentTransactionResponse refunded = paymentService.refundTransaction(
                UUID.randomUUID(), "admin@talentprep.io",
                new RefundRequest(verified.transactionId(), null, "Requested by user"));
        assertThat(refunded.refundStatus()).isEqualTo(RefundStatus.REFUNDED);
        assertThat(subscriptionService.getEffectiveEntitlement(userId).planCode()).isEqualTo(PlanCode.FREE);
    }

    @Test
    void webhookIdempotencyAndOutOfOrderProtection() {
        UUID userId = UUID.randomUUID();
        PaymentOrderResponse order = paymentService.createOrder(
                userId, "wh@talentprep.io",
                new CreatePaymentOrderRequest(PlanCode.PRO_PLUS, PaymentProvider.DUMMY),
                "wh-" + UUID.randomUUID());

        String capturedPayload = String.format(
                "{\"event\":\"payment.captured\",\"providerOrderId\":\"%s\",\"providerPaymentId\":\"pay_wh_%s\",\"amountMinor\":99900,\"currency\":\"INR\"}",
                order.providerOrderId(), UUID.randomUUID().toString().substring(0, 8));

        // 1. Webhook arrives before frontend callback -> activates subscription
        WebhookProcessingStatus s1 = webhookService.processWebhook(
                PaymentProvider.DUMMY, capturedPayload, "valid", "evt_" + UUID.randomUUID());
        assertThat(s1).isEqualTo(WebhookProcessingStatus.PROCESSED);
        assertThat(subscriptionService.getEffectiveEntitlement(userId).planCode()).isEqualTo(PlanCode.PRO_PLUS);

        // 2. Duplicate webhook eventId ignored
        String dupEvtId = "evt_dup_" + UUID.randomUUID();
        webhookService.processWebhook(PaymentProvider.DUMMY, capturedPayload, "valid", dupEvtId);
        WebhookProcessingStatus dupStatus = webhookService.processWebhook(
                PaymentProvider.DUMMY, capturedPayload, "valid", dupEvtId);
        assertThat(dupStatus).isEqualTo(WebhookProcessingStatus.DUPLICATE);

        // 3. Out-of-order FAILED webhook must NOT downgrade SUCCEEDED payment
        String failedPayload = String.format(
                "{\"event\":\"payment.failed\",\"providerOrderId\":\"%s\",\"providerPaymentId\":\"pay_fail_%s\",\"amountMinor\":99900,\"currency\":\"INR\"}",
                order.providerOrderId(), UUID.randomUUID().toString().substring(0, 8));
        webhookService.processWebhook(PaymentProvider.DUMMY, failedPayload, "valid", "evt_late_" + UUID.randomUUID());
        assertThat(paymentService.getOrder(userId, order.paymentOrderId()).status()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(subscriptionService.getEffectiveEntitlement(userId).planCode()).isEqualTo(PlanCode.PRO_PLUS);

        // 4. Invalid signature rejected
        assertThatThrownBy(() -> webhookService.processWebhook(
                PaymentProvider.DUMMY, capturedPayload, "invalid", "evt_bad"))
                .isInstanceOf(PaymentException.class);
    }

    @Test
    void dummyAndStripeRejectedAppropriatelyInProd() {
        PaymentProperties prodProps = new PaymentProperties();
        prodProps.setAllowDummyProvider(true);
        MockEnvironment prodEnv = new MockEnvironment().withProperty("spring.profiles.active", "prod");
        prodEnv.setActiveProfiles("prod");

        PaymentProviderFactory prodFactory = new PaymentProviderFactory(List.of(), prodProps, prodEnv);
        assertThatThrownBy(() -> prodFactory.resolve(PaymentProvider.DUMMY))
                .isInstanceOf(PaymentException.class)
                .extracting(e -> ((PaymentException) e).getErrorCode())
                .isEqualTo("DUMMY_PROVIDER_DISABLED");

        assertThatThrownBy(() -> providerFactory.resolve(PaymentProvider.STRIPE))
                .isInstanceOf(PaymentException.class)
                .extracting(e -> ((PaymentException) e).getErrorCode())
                .isEqualTo("PROVIDER_NOT_ENABLED");
    }
}
