package com.talentprep.payment.provider;

import com.talentprep.payment.entity.enums.PaymentMode;
import com.talentprep.payment.entity.enums.PaymentProvider;
import com.talentprep.payment.provider.model.*;

import java.util.Optional;

public interface PaymentProviderStrategy {

    PaymentProvider getProvider();

    PaymentMode getPaymentMode();

    CreateProviderOrderResult createOrder(CreateProviderOrderCommand command);

    default Optional<CreateProviderOrderResult> findOrderByReceipt(
            String receipt, long expectedAmountMinor, String expectedCurrency) {
        return Optional.empty();
    }

    ProviderVerificationResult verifyCheckout(VerifyCheckoutCommand command);

    ProviderVerificationResult fetchOrderPaymentStatus(String providerOrderId, long expectedAmountMinor, String expectedCurrency);

    ProviderRefundResult refundPayment(ProviderRefundCommand command);

    ParsedWebhookEvent verifyAndParseWebhook(String rawPayload, String signatureHeader, String eventIdHeader);
}
