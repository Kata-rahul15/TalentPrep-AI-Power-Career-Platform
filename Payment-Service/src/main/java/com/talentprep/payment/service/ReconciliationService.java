package com.talentprep.payment.service;

import com.talentprep.payment.config.PaymentProperties;
import com.talentprep.payment.entity.PaymentOrder;
import com.talentprep.payment.entity.enums.PaymentStatus;
import com.talentprep.payment.provider.PaymentProviderFactory;
import com.talentprep.payment.provider.PaymentProviderStrategy;
import com.talentprep.payment.provider.model.CreateProviderOrderResult;
import com.talentprep.payment.provider.model.ProviderVerificationResult;
import com.talentprep.payment.repository.PaymentOrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.function.Supplier;

@Service
public class ReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);

    private final PaymentOrderRepository orderRepository;
    private final PaymentProviderFactory providerFactory;
    private final PaymentService paymentService;
    private final SubscriptionService subscriptionService;
    private final PaymentProperties paymentProperties;
    private TransactionTemplate requiresNewTx;

    public ReconciliationService(
            PaymentOrderRepository orderRepository,
            PaymentProviderFactory providerFactory,
            PaymentService paymentService,
            SubscriptionService subscriptionService,
            PaymentProperties paymentProperties) {
        this.orderRepository = orderRepository;
        this.providerFactory = providerFactory;
        this.paymentService = paymentService;
        this.subscriptionService = subscriptionService;
        this.paymentProperties = paymentProperties;
    }

    @Autowired(required = false)
    public void setTransactionManager(PlatformTransactionManager transactionManager) {
        if (transactionManager != null) {
            TransactionTemplate rn = new TransactionTemplate(transactionManager);
            rn.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            this.requiresNewTx = rn;
        }
    }

    public int reconcilePendingOrders() {
        Instant cutoff = Instant.now().minus(paymentProperties.getReconciliationLookbackMinutes(), ChronoUnit.MINUTES);
        List<PaymentOrder> candidates = orderRepository.findTop50ByStatusInAndUpdatedAtBeforeOrderByUpdatedAtAsc(
                List.of(PaymentStatus.CREATED, PaymentStatus.PENDING, PaymentStatus.PROCESSING), cutoff);

        int reconciled = 0;
        for (PaymentOrder candidate : candidates) {
            try {
                if (reconcileSingleCandidate(candidate)) {
                    reconciled++;
                }
            } catch (Exception ex) {
                log.warn("[RECONCILIATION] Failed checking order {}: {}", candidate.getId(), ex.getMessage());
            }
        }
        return reconciled;
    }

    private boolean reconcileSingleCandidate(PaymentOrder candidate) {
        PaymentProviderStrategy strategy = providerFactory.resolve(candidate.getProvider());
        String resolvedProviderOrderId = candidate.getProviderOrderId();
        if ((resolvedProviderOrderId == null || resolvedProviderOrderId.isBlank()) && candidate.getReceipt() != null) {
            CreateProviderOrderResult recoveredOrder = strategy.findOrderByReceipt(
                    candidate.getReceipt(), candidate.getAmountMinor(), candidate.getCurrency()).orElse(null);
            if (recoveredOrder != null) {
                resolvedProviderOrderId = recoveredOrder.providerOrderId();
            }
        }
        if (resolvedProviderOrderId == null || resolvedProviderOrderId.isBlank()) {
            return false;
        }

        final String providerOrderId = resolvedProviderOrderId;
        ProviderVerificationResult status = strategy.fetchOrderPaymentStatus(
                providerOrderId, candidate.getAmountMinor(), candidate.getCurrency());

        return runRequiresNew(() -> {
            PaymentOrder locked = orderRepository.findByIdForUpdate(candidate.getId()).orElse(null);
            if (locked == null || locked.getStatus() == PaymentStatus.SUCCEEDED) {
                return false;
            }
            boolean changed = false;
            if (locked.getProviderOrderId() == null || locked.getProviderOrderId().isBlank()) {
                locked.setProviderOrderId(providerOrderId);
                orderRepository.save(locked);
                changed = true;
            }
            if (status.status() != locked.getStatus() && locked.getStatus().canTransitionTo(status.status())) {
                paymentService.upsertTransaction(locked, status, null);
                paymentService.transitionOrder(locked, status.status(), status.failureCode(), status.failureMessage());
                if (locked.getStatus() == PaymentStatus.SUCCEEDED) {
                    subscriptionService.activateFromPaidOrder(locked);
                }
                changed = true;
            }
            return changed;
        });
    }

    public int expireStaleCreatedOrders() {
        Instant now = Instant.now();
        List<PaymentOrder> stale = orderRepository.findTop50ByStatusInAndExpiresAtBefore(
                List.of(PaymentStatus.CREATED, PaymentStatus.PENDING), now);
        int cancelledOrResolved = 0;
        for (PaymentOrder order : stale) {
            try {
                PaymentProviderStrategy strategy = providerFactory.resolve(order.getProvider());
                String providerOrderId = order.getProviderOrderId();
                if ((providerOrderId == null || providerOrderId.isBlank()) && order.getReceipt() != null) {
                    CreateProviderOrderResult recovered = strategy.findOrderByReceipt(
                            order.getReceipt(), order.getAmountMinor(), order.getCurrency()).orElse(null);
                    if (recovered != null) {
                        providerOrderId = recovered.providerOrderId();
                    }
                }

                ProviderVerificationResult providerStatus = null;
                if (providerOrderId != null && !providerOrderId.isBlank()) {
                    // Check Razorpay before expiring so a captured/in-flight payment is never wrongly cancelled.
                    providerStatus = strategy.fetchOrderPaymentStatus(
                            providerOrderId, order.getAmountMinor(), order.getCurrency());
                }

                final String finalProviderOrderId = providerOrderId;
                final ProviderVerificationResult resolvedStatus = providerStatus;
                boolean updated = runRequiresNew(() -> {
                    PaymentOrder locked = orderRepository.findByIdForUpdate(order.getId()).orElse(null);
                    if (locked == null || locked.getStatus() == PaymentStatus.SUCCEEDED
                            || locked.getStatus() == PaymentStatus.CANCELLED) {
                        return false;
                    }
                    if (locked.getProviderOrderId() == null && finalProviderOrderId != null) {
                        locked.setProviderOrderId(finalProviderOrderId);
                    }
                    if (resolvedStatus != null && resolvedStatus.status() == PaymentStatus.SUCCEEDED) {
                        paymentService.upsertTransaction(locked, resolvedStatus, null);
                        paymentService.transitionOrder(locked, PaymentStatus.SUCCEEDED, null, null);
                        subscriptionService.activateFromPaidOrder(locked);
                        return true;
                    }
                    if (resolvedStatus != null && resolvedStatus.status() == PaymentStatus.PROCESSING) {
                        paymentService.upsertTransaction(locked, resolvedStatus, null);
                        paymentService.transitionOrder(locked, PaymentStatus.PROCESSING, null, null);
                        return true;
                    }
                    if (resolvedStatus != null
                            && resolvedStatus.status() == PaymentStatus.FAILED
                            && resolvedStatus.providerPaymentId() != null) {
                        paymentService.upsertTransaction(locked, resolvedStatus, null);
                        paymentService.transitionOrder(locked, PaymentStatus.FAILED,
                                resolvedStatus.failureCode(), resolvedStatus.failureMessage());
                        return true;
                    }
                    paymentService.transitionOrder(locked, PaymentStatus.CANCELLED,
                            "ORDER_EXPIRED", "Checkout window expired before completion.");
                    paymentService.upsertCancelledTransaction(
                            locked, "ORDER_EXPIRED", "Checkout window expired before completion.");
                    return true;
                });
                if (updated) {
                    cancelledOrResolved++;
                }
            } catch (Exception ex) {
                log.warn("[RECONCILIATION] Skipping expiry for order {} while provider check uncertain: {}",
                        order.getId(), ex.getMessage());
            }
        }
        return cancelledOrResolved;
    }

    private <T> T runRequiresNew(Supplier<T> supplier) {
        if (requiresNewTx != null) {
            return requiresNewTx.execute(status -> supplier.get());
        }
        return supplier.get();
    }
}
