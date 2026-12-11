package com.talentprep.payment.provider;

import com.talentprep.payment.config.PaymentProperties;
import com.talentprep.payment.entity.enums.PaymentProvider;
import com.talentprep.payment.exception.PaymentException;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Component
public class PaymentProviderFactory {

    private final Map<PaymentProvider, PaymentProviderStrategy> strategies = new EnumMap<>(PaymentProvider.class);
    private final PaymentProperties paymentProperties;
    private final Environment environment;

    public PaymentProviderFactory(
            List<PaymentProviderStrategy> strategyList,
            PaymentProperties paymentProperties,
            Environment environment) {
        for (PaymentProviderStrategy strategy : strategyList) {
            strategies.put(strategy.getProvider(), strategy);
        }
        this.paymentProperties = paymentProperties;
        this.environment = environment;
    }

    public PaymentProviderStrategy resolve(PaymentProvider requestedProvider) {
        PaymentProvider effective = requestedProvider != null
                ? requestedProvider
                : paymentProperties.getDefaultProvider();

        if (effective == PaymentProvider.STRIPE) {
            throw new PaymentException(HttpStatus.UNPROCESSABLE_CONTENT, "PROVIDER_NOT_ENABLED",
                    "Stripe is not enabled in V1. Please use Razorpay.");
        }

        if (effective == PaymentProvider.DUMMY) {
            boolean nonProdProfile = environment.acceptsProfiles(Profiles.of("local", "test"));
            if (!paymentProperties.isAllowDummyProvider() || !nonProdProfile) {
                throw new PaymentException(HttpStatus.FORBIDDEN, "DUMMY_PROVIDER_DISABLED",
                        "Dummy payment provider is restricted to local/test environments.");
            }
        }

        PaymentProviderStrategy strategy = strategies.get(effective);
        if (strategy == null) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "UNSUPPORTED_PROVIDER",
                    "Payment provider is not registered: " + effective);
        }
        return strategy;
    }
}
