package com.talentprep.payment.service;

import tools.jackson.databind.ObjectMapper;
import com.talentprep.payment.config.PaymentProperties;
import com.talentprep.payment.config.RazorpayProperties;
import com.talentprep.payment.dto.request.CreatePaymentOrderRequest;
import com.talentprep.payment.dto.request.RefundRequest;
import com.talentprep.payment.dto.request.VerifyPaymentRequest;
import com.talentprep.payment.dto.response.*;
import com.talentprep.payment.entity.AdminAuditLog;
import com.talentprep.payment.entity.BillingProfile;
import com.talentprep.payment.entity.PaymentOrder;
import com.talentprep.payment.entity.PaymentTransaction;
import com.talentprep.payment.entity.Plan;
import com.talentprep.payment.entity.enums.*;
import com.talentprep.payment.exception.PaymentException;
import com.talentprep.payment.provider.PaymentProviderFactory;
import com.talentprep.payment.provider.PaymentProviderStrategy;
import com.talentprep.payment.provider.model.*;
import com.talentprep.payment.provider.razorpay.RazorpaySignatureVerifier;
import com.talentprep.payment.repository.AdminAuditLogRepository;
import com.talentprep.payment.repository.BillingProfileRepository;
import com.talentprep.payment.repository.PaymentOrderRepository;
import com.talentprep.payment.repository.PaymentTransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private static final int ORDER_LOCK_STRIPES = 256;
    private static final Object[] ORDER_LOCK_POOL = new Object[ORDER_LOCK_STRIPES];

    static {
        for (int i = 0; i < ORDER_LOCK_STRIPES; i++) {
            ORDER_LOCK_POOL[i] = new Object();
        }
    }

    private final PaymentOrderRepository orderRepository;
    private final PaymentTransactionRepository txRepository;
    private final BillingProfileRepository billingProfileRepository;
    private final AdminAuditLogRepository auditLogRepository;
    private final PlanService planService;
    private final SubscriptionService subscriptionService;
    private final PaymentProviderFactory providerFactory;
    private final RazorpaySignatureVerifier signatureVerifier;
    private final PaymentProperties paymentProperties;
    private final RazorpayProperties razorpayProperties;
    private final Environment environment;
    private final ObjectMapper objectMapper;
    private TransactionTemplate txTemplate;
    private TransactionTemplate requiresNewTx;

    public PaymentService(
            PaymentOrderRepository orderRepository,
            PaymentTransactionRepository txRepository,
            BillingProfileRepository billingProfileRepository,
            AdminAuditLogRepository auditLogRepository,
            PlanService planService,
            SubscriptionService subscriptionService,
            PaymentProviderFactory providerFactory,
            RazorpaySignatureVerifier signatureVerifier,
            PaymentProperties paymentProperties,
            RazorpayProperties razorpayProperties,
            Environment environment,
            ObjectMapper objectMapper) {
        this.orderRepository = orderRepository;
        this.txRepository = txRepository;
        this.billingProfileRepository = billingProfileRepository;
        this.auditLogRepository = auditLogRepository;
        this.planService = planService;
        this.subscriptionService = subscriptionService;
        this.providerFactory = providerFactory;
        this.signatureVerifier = signatureVerifier;
        this.paymentProperties = paymentProperties;
        this.razorpayProperties = razorpayProperties;
        this.environment = environment;
        this.objectMapper = objectMapper;
    }

    @Autowired(required = false)
    public void setTransactionManager(PlatformTransactionManager transactionManager) {
        if (transactionManager != null) {
            this.txTemplate = new TransactionTemplate(transactionManager);
            TransactionTemplate rn = new TransactionTemplate(transactionManager);
            rn.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            this.requiresNewTx = rn;
        }
    }

    @Transactional(readOnly = true)
    public BillingConfigResponse getBillingConfig() {
        boolean dummyAllowed = paymentProperties.isAllowDummyProvider()
                && environment.acceptsProfiles(Profiles.of("local", "test"));
        return new BillingConfigResponse(
                paymentProperties.getDefaultProvider(),
                razorpayProperties.isEnabled(),
                razorpayProperties.isTestMode(),
                razorpayProperties.isTestMode() ? PaymentMode.TEST : PaymentMode.LIVE,
                razorpayProperties.getKeyId(),
                dummyAllowed,
                razorpayProperties.isTestMode()
                        ? "Razorpay Test Mode active. Use provider-approved test UPI (e.g. success@razorpay) or Razorpay test methods. No real money is charged."
                        : "Live Razorpay billing is active."
        );
    }

    public PaymentOrderResponse createOrder(UUID userId, String email, CreatePaymentOrderRequest request, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "MISSING_IDEMPOTENCY_KEY",
                    "Idempotency-Key header is required.");
        }
        String trimmedKey = idempotencyKey.trim();

        Plan plan = planService.requirePlan(request.planCode());
        if (!plan.isActive() || plan.getAmountMinor() <= 0 || plan.getPlanCode() == PlanCode.FREE) {
            throw new PaymentException(HttpStatus.UNPROCESSABLE_CONTENT, "PLAN_NOT_PURCHASABLE",
                    "Selected plan cannot be purchased via checkout: " + request.planCode());
        }

        PaymentProviderStrategy strategy = providerFactory.resolve(request.provider());
        String requestHash = signatureVerifier.sha256Hex(
                plan.getPlanCode().name() + "|" + strategy.getProvider().name() + "|"
                        + plan.getAmountMinor() + "|" + plan.getCurrency());

        Object stripeLock = ORDER_LOCK_POOL[Math.floorMod((userId + "|" + trimmedKey).hashCode(), ORDER_LOCK_STRIPES)];
        synchronized (stripeLock) {
            try {
                runRequiresNew(() -> {
                    ensureBillingProfile(userId, email);
                    return null;
                });
            } catch (DataIntegrityViolationException ignoredConcurrentProfile) {
                // Concurrent profile insert already committed in another thread.
            }

            ClaimedOrderResult claimed;
            try {
                claimed = runRequiresNew(() -> claimOrLoadOrderForIdempotency(
                        userId, plan, strategy, trimmedKey, requestHash));
            } catch (DataIntegrityViolationException concurrentInsert) {
                claimed = runRequiresNew(() -> loadExistingOrderForIdempotency(userId, trimmedKey, requestHash));
            }

            PaymentOrder order = claimed.order();
            if (order.getProviderOrderId() != null && !order.getProviderOrderId().isBlank()) {
                runRequiresNew(() -> {
                    ensureInitialTransaction(order);
                    return null;
                });
                return toOrderResponse(order);
            }

            boolean recoverViaReceiptFirst = claimed.wasAlreadyAttempted();
            CreateProviderOrderResult providerOrder = null;
            if (recoverViaReceiptFirst && order.getReceipt() != null) {
                try {
                    providerOrder = strategy.findOrderByReceipt(
                            order.getReceipt(), order.getAmountMinor(), order.getCurrency()).orElse(null);
                    if (providerOrder != null) {
                        log.info("[PAYMENT] Recovered existing providerOrderId={} via receipt={} for idempotencyKey={}",
                                providerOrder.providerOrderId(), order.getReceipt(), trimmedKey);
                    }
                } catch (Exception ex) {
                    log.warn("[PAYMENT] Receipt reconciliation lookup failed for order={} receipt={}: {}",
                            order.getId(), order.getReceipt(), ex.getMessage());
                }
            }

            if (providerOrder == null) {
                runRequiresNew(() -> {
                    orderRepository.findByIdForUpdate(order.getId()).ifPresent(locked -> {
                        if (!locked.isProviderCallAttempted()) {
                            locked.setProviderCallAttempted(true);
                            orderRepository.save(locked);
                        }
                    });
                    return null;
                });

                try {
                    providerOrder = strategy.createOrder(new CreateProviderOrderCommand(
                            order.getId(),
                            userId,
                            plan.getPlanCode(),
                            order.getAmountMinor(),
                            order.getCurrency(),
                            order.getReceipt(),
                            trimmedKey
                    ));
                } catch (PaymentException pex) {
                    if (pex.getStatus() == HttpStatus.BAD_REQUEST) {
                        runRequiresNew(() -> {
                            orderRepository.findByIdForUpdate(order.getId()).ifPresent(locked -> {
                                locked.setStatus(PaymentStatus.FAILED);
                                locked.setFailureCode(pex.getErrorCode());
                                locked.setFailureMessage(pex.getMessage());
                                orderRepository.save(locked);
                            });
                            return null;
                        });
                    }
                    throw pex;
                }
            }

            final CreateProviderOrderResult finalProviderOrder = providerOrder;
            PaymentOrder finalized = runRequiresNew(() -> {
                PaymentOrder locked = orderRepository.findByIdForUpdate(order.getId())
                        .orElseThrow(() -> new PaymentException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND",
                                "Payment order vanished during initialization."));
                if (locked.getProviderOrderId() == null || locked.getProviderOrderId().isBlank()) {
                    locked.setProviderOrderId(finalProviderOrder.providerOrderId());
                    locked.setPaymentMode(finalProviderOrder.paymentMode());
                    locked.setCheckoutPayload(serializeMap(finalProviderOrder.checkoutConfig()));
                }
                if (locked.getStatus() == PaymentStatus.CREATED) {
                    locked.setStatus(PaymentStatus.PENDING);
                }
                PaymentOrder saved = orderRepository.save(locked);
                ensureInitialTransaction(saved);
                return saved;
            });

            log.info("[PAYMENT] Initiated order id={} providerOrderId={} provider={} mode={} plan={} user={} status={}",
                    finalized.getId(), finalized.getProviderOrderId(), finalized.getProvider(),
                    finalized.getPaymentMode(), finalized.getPlanCode(), userId, finalized.getStatus());
            return toOrderResponse(finalized);
        }
    }

    private ClaimedOrderResult claimOrLoadOrderForIdempotency(
            UUID userId,
            Plan plan,
            PaymentProviderStrategy strategy,
            String trimmedKey,
            String requestHash) {
        Optional<PaymentOrder> existingOpt = orderRepository.findByUserIdAndIdempotencyKeyForUpdate(userId, trimmedKey);
        if (existingOpt.isPresent()) {
            PaymentOrder existing = existingOpt.get();
            if (!requestHash.equals(existing.getRequestHash())) {
                throw new PaymentException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_CONFLICT",
                        "The idempotency key was already used for a different order request.");
            }
            return new ClaimedOrderResult(existing, existing.isProviderCallAttempted());
        }

        UUID orderId = UUID.randomUUID();
        String receipt = "tp_" + orderId.toString().replace("-", "").substring(0, 20);
        Instant expiresAt = Instant.now().plus(paymentProperties.getOrderStaleMinutes(), ChronoUnit.MINUTES);

        PaymentOrder draft = PaymentOrder.builder()
                .id(orderId)
                .userId(userId)
                .planId(plan.getId())
                .planCode(plan.getPlanCode())
                .provider(strategy.getProvider())
                .providerOrderId(null)
                .receipt(receipt)
                .providerCallAttempted(false)
                .idempotencyKey(trimmedKey)
                .amountMinor(plan.getAmountMinor())
                .currency(plan.getCurrency())
                .paymentMode(strategy.getPaymentMode())
                .status(PaymentStatus.CREATED)
                .requestHash(requestHash)
                .expiresAt(expiresAt)
                .build();

        PaymentOrder saved = orderRepository.saveAndFlush(draft);
        return new ClaimedOrderResult(saved, false);
    }

    private ClaimedOrderResult loadExistingOrderForIdempotency(UUID userId, String trimmedKey, String requestHash) {
        PaymentOrder existing = orderRepository.findByUserIdAndIdempotencyKey(userId, trimmedKey)
                .orElseThrow(() -> new PaymentException(HttpStatus.CONFLICT, "ORDER_CONCURRENT_CONFLICT",
                        "Concurrent payment order lookup failed."));
        if (!requestHash.equals(existing.getRequestHash())) {
            throw new PaymentException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_CONFLICT",
                    "The idempotency key was already used for a different order request.");
        }
        return new ClaimedOrderResult(existing, existing.isProviderCallAttempted());
    }

    public PaymentOrderResponse cancelOrder(UUID userId, UUID paymentOrderId, String reason) {
        PaymentOrder snapshot = runRequiresNew(() -> {
            PaymentOrder order = orderRepository.findById(paymentOrderId)
                    .orElseThrow(() -> new PaymentException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND",
                            "Payment order not found."));
            if (!order.getUserId().equals(userId)) {
                throw new PaymentException(HttpStatus.FORBIDDEN, "ORDER_FORBIDDEN",
                        "You are not authorized to cancel this payment order.");
            }
            return order;
        });

        if (snapshot.getStatus() == PaymentStatus.SUCCEEDED) {
            runRequiresNew(() -> {
                PaymentOrder locked = orderRepository.findByIdForUpdate(paymentOrderId).orElse(snapshot);
                subscriptionService.activateFromPaidOrder(locked);
                return null;
            });
            return toOrderResponse(snapshot);
        }

        if (snapshot.getStatus() == PaymentStatus.PROCESSING || snapshot.getStatus() == PaymentStatus.CANCELLED) {
            return toOrderResponse(snapshot);
        }

        // Verify actual payment status at provider before confirming checkout cancellation.
        ProviderVerificationResult providerStatus = null;
        boolean providerOutcomeUncertain = false;
        if (snapshot.getProviderOrderId() != null && !snapshot.getProviderOrderId().isBlank()) {
            try {
                PaymentProviderStrategy strategy = providerFactory.resolve(snapshot.getProvider());
                providerStatus = strategy.fetchOrderPaymentStatus(
                        snapshot.getProviderOrderId(), snapshot.getAmountMinor(), snapshot.getCurrency());
            } catch (Exception ex) {
                providerOutcomeUncertain = true;
                log.warn("[PAYMENT] Uncertain outcome on checkout cancel for order={} providerOrderId={}: {}",
                        paymentOrderId, snapshot.getProviderOrderId(), ex.getMessage());
            }
        }

        final ProviderVerificationResult resolvedProviderStatus = providerStatus;
        final boolean uncertain = providerOutcomeUncertain;
        final String cancelMsg = (reason != null && !reason.isBlank())
                ? reason.trim()
                : "Checkout dismissed by user before payment completion.";

        PaymentOrder updated = runRequiresNew(() -> {
            PaymentOrder locked = orderRepository.findByIdForUpdate(paymentOrderId)
                    .orElseThrow(() -> new PaymentException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND",
                            "Payment order not found."));
            // Re-check inside lock against concurrent webhook capture.
            if (locked.getStatus() == PaymentStatus.SUCCEEDED) {
                subscriptionService.activateFromPaidOrder(locked);
                return locked;
            }
            if (locked.getStatus() == PaymentStatus.PROCESSING) {
                return locked;
            }

            if (resolvedProviderStatus != null && resolvedProviderStatus.status() == PaymentStatus.SUCCEEDED) {
                upsertTransaction(locked, resolvedProviderStatus, null);
                transitionOrder(locked, PaymentStatus.SUCCEEDED, null, null);
                subscriptionService.activateFromPaidOrder(locked);
                log.info("[PAYMENT] Cancel callback rescued captured payment order={} providerPaymentId={}",
                        locked.getId(), resolvedProviderStatus.providerPaymentId());
                return locked;
            }

            if (uncertain || (resolvedProviderStatus != null && resolvedProviderStatus.status() == PaymentStatus.PROCESSING)) {
                PaymentStatus retained = resolvedProviderStatus != null
                        ? resolvedProviderStatus.status()
                        : PaymentStatus.PENDING;
                transitionOrder(locked, retained, null, "Payment outcome pending provider confirmation.");
                ensureInitialTransaction(locked);
                return locked;
            }

            if (resolvedProviderStatus != null
                    && resolvedProviderStatus.status() == PaymentStatus.FAILED
                    && resolvedProviderStatus.providerPaymentId() != null) {
                upsertTransaction(locked, resolvedProviderStatus, null);
                transitionOrder(locked, PaymentStatus.FAILED,
                        resolvedProviderStatus.failureCode(), resolvedProviderStatus.failureMessage());
                return locked;
            }

            transitionOrder(locked, PaymentStatus.CANCELLED, "CHECKOUT_CANCELLED", cancelMsg);
            upsertCancelledTransaction(locked, "CHECKOUT_CANCELLED", cancelMsg);
            log.info("[PAYMENT] Marked abandoned order id={} status=CANCELLED reason={}", locked.getId(), cancelMsg);
            return locked;
        });

        return toOrderResponse(updated);
    }

    public PaymentOrderResponse reconcileSingleOrder(UUID userId, UUID paymentOrderId) {
        PaymentOrder snapshot = runRequiresNew(() -> {
            PaymentOrder order = orderRepository.findById(paymentOrderId)
                    .orElseThrow(() -> new PaymentException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND",
                            "Payment order not found."));
            if (userId != null && !order.getUserId().equals(userId)) {
                throw new PaymentException(HttpStatus.FORBIDDEN, "ORDER_FORBIDDEN",
                        "You are not authorized to access this payment order.");
            }
            return order;
        });

        if (snapshot.getStatus() == PaymentStatus.SUCCEEDED) {
            return toOrderResponse(snapshot);
        }

        PaymentProviderStrategy strategy = providerFactory.resolve(snapshot.getProvider());
        String resolvedProviderOrderId = snapshot.getProviderOrderId();
        if ((resolvedProviderOrderId == null || resolvedProviderOrderId.isBlank()) && snapshot.getReceipt() != null) {
            CreateProviderOrderResult recovered = strategy.findOrderByReceipt(
                    snapshot.getReceipt(), snapshot.getAmountMinor(), snapshot.getCurrency()).orElse(null);
            if (recovered != null) {
                resolvedProviderOrderId = recovered.providerOrderId();
            }
        }
        if (resolvedProviderOrderId == null || resolvedProviderOrderId.isBlank()) {
            return toOrderResponse(snapshot);
        }

        ProviderVerificationResult status = strategy.fetchOrderPaymentStatus(
                resolvedProviderOrderId, snapshot.getAmountMinor(), snapshot.getCurrency());
        final String finalProviderOrderId = resolvedProviderOrderId;

        PaymentOrder updated = runRequiresNew(() -> {
            PaymentOrder locked = orderRepository.findByIdForUpdate(paymentOrderId).orElse(snapshot);
            if (locked.getProviderOrderId() == null) {
                locked.setProviderOrderId(finalProviderOrderId);
            }
            if (locked.getStatus() == PaymentStatus.SUCCEEDED) {
                subscriptionService.activateFromPaidOrder(locked);
                return locked;
            }
            if (locked.getStatus().canTransitionTo(status.status())) {
                if (status.status() == PaymentStatus.CANCELLED) {
                    upsertCancelledTransaction(locked, status.failureCode(), status.failureMessage());
                } else {
                    upsertTransaction(locked, status, null);
                }
                transitionOrder(locked, status.status(), status.failureCode(), status.failureMessage());
                if (locked.getStatus() == PaymentStatus.SUCCEEDED) {
                    subscriptionService.activateFromPaidOrder(locked);
                }
            }
            return locked;
        });

        return toOrderResponse(updated);
    }

    @Transactional
    public PaymentVerificationResponse verifyPayment(UUID userId, VerifyPaymentRequest request) {
        PaymentOrder order = orderRepository.findByIdForUpdate(request.paymentOrderId())
                .orElseThrow(() -> new PaymentException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND",
                        "Payment order not found."));

        if (!order.getUserId().equals(userId)) {
            throw new PaymentException(HttpStatus.FORBIDDEN, "ORDER_FORBIDDEN",
                    "You are not authorized to verify this payment order.");
        }

        if (!order.getProviderOrderId().equals(request.providerOrderId().trim())) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "PROVIDER_ORDER_MISMATCH",
                    "Provider order ID does not match the local order.");
        }

        if (order.getStatus() == PaymentStatus.SUCCEEDED) {
            PaymentTransaction existingTx = txRepository.findFirstByPaymentOrderIdOrderByCreatedAtDesc(order.getId()).orElse(null);
            var sub = subscriptionService.activateFromPaidOrder(order);
            return new PaymentVerificationResponse(
                    order.getId(),
                    existingTx != null ? existingTx.getId() : null,
                    PaymentStatus.SUCCEEDED,
                    order.getPaymentMode(),
                    order.getPlanCode(),
                    true,
                    sub.getCurrentPeriodEnd(),
                    "Payment already verified and entitlement is active."
            );
        }

        PaymentProviderStrategy strategy = providerFactory.resolve(order.getProvider());
        ProviderVerificationResult verification = strategy.verifyCheckout(new VerifyCheckoutCommand(
                order.getId(),
                order.getProviderOrderId(),
                request.providerPaymentId().trim(),
                request.signature().trim(),
                order.getAmountMinor(),
                order.getCurrency()
        ));

        PaymentTransaction tx = upsertTransaction(order, verification, request.signature().trim());

        if (!verification.signatureValid()) {
            transitionOrder(order, PaymentStatus.FAILED, verification.failureCode(), verification.failureMessage());
            throw new PaymentException(HttpStatus.BAD_REQUEST, "INVALID_PAYMENT_SIGNATURE",
                    "Payment signature verification failed.");
        }

        transitionOrder(order, verification.status(), verification.failureCode(), verification.failureMessage());

        boolean granted = false;
        Instant expiresAt = null;
        String message;
        if (order.getStatus() == PaymentStatus.SUCCEEDED) {
            var sub = subscriptionService.activateFromPaidOrder(order);
            granted = true;
            expiresAt = sub.getCurrentPeriodEnd();
            message = "Payment verified and subscription activated.";
        } else if (order.getStatus() == PaymentStatus.PROCESSING || order.getStatus() == PaymentStatus.PENDING) {
            message = "Payment verification is in progress. Access will activate once captured.";
        } else {
            message = verification.failureMessage() != null ? verification.failureMessage() : "Payment did not succeed.";
        }

        return new PaymentVerificationResponse(
                order.getId(),
                tx.getId(),
                order.getStatus(),
                order.getPaymentMode(),
                order.getPlanCode(),
                granted,
                expiresAt,
                message
        );
    }

    @Transactional(readOnly = true)
    public PaymentOrderResponse getOrder(UUID userId, UUID paymentOrderId) {
        PaymentOrder order = orderRepository.findById(paymentOrderId)
                .orElseThrow(() -> new PaymentException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND",
                        "Payment order not found."));
        if (!order.getUserId().equals(userId)) {
            throw new PaymentException(HttpStatus.FORBIDDEN, "ORDER_FORBIDDEN",
                    "You do not have access to this payment order.");
        }
        return toOrderResponse(order);
    }

    @Transactional(readOnly = true)
    public Page<PaymentTransactionResponse> getUserHistory(UUID userId, PaymentStatus status, Pageable pageable) {
        Page<PaymentTransaction> page = status != null
                ? txRepository.findAllByUserIdAndStatusOrderByCreatedAtDesc(userId, status, pageable)
                : txRepository.findAllByUserIdOrderByCreatedAtDesc(userId, pageable);
        return page.map(this::toTransactionResponse);
    }

    @Transactional
    public PaymentTransactionResponse refundTransaction(UUID adminId, String adminEmail, RefundRequest request) {
        PaymentTransaction tx = txRepository.findByIdForUpdate(request.paymentTransactionId())
                .orElseThrow(() -> new PaymentException(HttpStatus.NOT_FOUND, "TRANSACTION_NOT_FOUND",
                        "Payment transaction not found."));

        if (tx.getStatus() != PaymentStatus.SUCCEEDED) {
            throw new PaymentException(HttpStatus.UNPROCESSABLE_CONTENT, "INVALID_REFUND_STATE",
                    "Only SUCCEEDED payments can be refunded.");
        }
        if (tx.getRefundStatus() == RefundStatus.REFUNDED) {
            return toTransactionResponse(tx);
        }

        long refundAmount = request.amountMinor() != null ? request.amountMinor() : tx.getAmountMinor();
        if (refundAmount > tx.getAmountMinor()) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "INVALID_REFUND_AMOUNT",
                    "Refund amount cannot exceed original transaction amount.");
        }

        PaymentProviderStrategy strategy = providerFactory.resolve(tx.getProvider());
        tx.setRefundStatus(RefundStatus.REFUND_PENDING);
        txRepository.save(tx);

        ProviderRefundResult refundResult = strategy.refundPayment(new ProviderRefundCommand(
                tx.getProviderPaymentId(),
                refundAmount,
                request.reason().trim()
        ));

        tx.setRefundStatus(refundResult.refundStatus());
        tx.setProviderRefundId(refundResult.providerRefundId());
        if (refundResult.refundStatus() == RefundStatus.REFUNDED) {
            tx.setRefundedAmountMinor(refundResult.refundedAmountMinor());
            tx.setRefundedAt(Instant.now());
            if (refundAmount >= tx.getAmountMinor()) {
                subscriptionService.revokeByPaymentOrderIfActive(
                        tx.getPaymentOrderId(), adminId, adminEmail, "Full refund processed: " + request.reason());
            }
        } else if (refundResult.refundStatus() == RefundStatus.REFUND_FAILED) {
            tx.setFailureMessage(refundResult.failureMessage());
        }
        PaymentTransaction saved = txRepository.save(tx);

        auditLogRepository.save(AdminAuditLog.builder()
                .adminUserId(adminId)
                .adminEmail(adminEmail)
                .targetUserId(tx.getUserId())
                .action("REFUND_" + saved.getRefundStatus().name())
                .reason(request.reason().trim())
                .metadata(String.format("{\"transactionId\":\"%s\",\"amountMinor\":%d}", saved.getId(), refundAmount))
                .build());

        return toTransactionResponse(saved);
    }

    public void ensureInitialTransaction(PaymentOrder order) {
        if (order.getId() == null) return;
        List<PaymentTransaction> existingForOrder = txRepository.findAllByPaymentOrderId(order.getId());
        if (!existingForOrder.isEmpty()) {
            return;
        }
        txRepository.save(PaymentTransaction.builder()
                .paymentOrderId(order.getId())
                .userId(order.getUserId())
                .provider(order.getProvider())
                .providerPaymentId(null)
                .status(order.getStatus() == PaymentStatus.CREATED ? PaymentStatus.PENDING : order.getStatus())
                .refundStatus(RefundStatus.NONE)
                .amountMinor(order.getAmountMinor())
                .refundedAmountMinor(0L)
                .currency(order.getCurrency())
                .paymentMode(order.getPaymentMode())
                .build());
    }

    public PaymentTransaction upsertCancelledTransaction(PaymentOrder order, String failCode, String failMsg) {
        List<PaymentTransaction> existingForOrder = txRepository.findAllByPaymentOrderId(order.getId());
        PaymentTransaction candidate = existingForOrder.stream()
                .filter(t -> t.getStatus() == PaymentStatus.SUCCEEDED)
                .findFirst()
                .orElseGet(() -> existingForOrder.isEmpty() ? null : existingForOrder.get(0));
        if (candidate != null) {
            if (candidate.getStatus().canTransitionTo(PaymentStatus.CANCELLED)) {
                candidate.setStatus(PaymentStatus.CANCELLED);
                candidate.setFailureCode(failCode);
                candidate.setFailureMessage(failMsg);
                return txRepository.save(candidate);
            }
            return candidate;
        }
        return txRepository.save(PaymentTransaction.builder()
                .paymentOrderId(order.getId())
                .userId(order.getUserId())
                .provider(order.getProvider())
                .status(PaymentStatus.CANCELLED)
                .refundStatus(RefundStatus.NONE)
                .amountMinor(order.getAmountMinor())
                .refundedAmountMinor(0L)
                .currency(order.getCurrency())
                .paymentMode(order.getPaymentMode())
                .failureCode(failCode)
                .failureMessage(failMsg)
                .build());
    }

    public PaymentTransaction upsertTransaction(PaymentOrder order, ProviderVerificationResult res, String signature) {
        String providerPaymentId = (res.providerPaymentId() != null && !res.providerPaymentId().isBlank())
                ? res.providerPaymentId().trim()
                : null;

        PaymentTransaction targetTx = null;
        if (providerPaymentId != null) {
            targetTx = txRepository.findByProviderAndProviderPaymentId(order.getProvider(), providerPaymentId).orElse(null);
        }

        if (targetTx == null) {
            List<PaymentTransaction> orderTxs = txRepository.findAllByPaymentOrderId(order.getId());
            targetTx = orderTxs.stream()
                    .filter(t -> t.getProviderPaymentId() == null || t.getProviderPaymentId().isBlank())
                    .findFirst()
                    .or(() -> orderTxs.stream()
                            .filter(t -> providerPaymentId == null || providerPaymentId.equals(t.getProviderPaymentId()))
                            .findFirst())
                    .orElse(null);
        }

        if (targetTx != null) {
            if (providerPaymentId != null && (targetTx.getProviderPaymentId() == null || targetTx.getProviderPaymentId().isBlank())) {
                targetTx.setProviderPaymentId(providerPaymentId);
            }
            if (signature != null && !signature.isBlank()) {
                targetTx.setProviderSignature(signature);
            }
            if (targetTx.getStatus().canTransitionTo(res.status())) {
                targetTx.setStatus(res.status());
            }
            if (res.paidAt() != null && targetTx.getPaidAt() == null) {
                targetTx.setPaidAt(res.paidAt());
            }
            if (targetTx.getStatus() == PaymentStatus.SUCCEEDED) {
                targetTx.setFailureCode(null);
                targetTx.setFailureMessage(null);
            } else {
                if (res.failureCode() != null) targetTx.setFailureCode(res.failureCode());
                if (res.failureMessage() != null) targetTx.setFailureMessage(res.failureMessage());
            }
            return txRepository.save(targetTx);
        }

        PaymentTransaction tx = PaymentTransaction.builder()
                .paymentOrderId(order.getId())
                .userId(order.getUserId())
                .provider(order.getProvider())
                .providerPaymentId(providerPaymentId)
                .providerSignature(signature)
                .status(res.status())
                .refundStatus(RefundStatus.NONE)
                .amountMinor(order.getAmountMinor())
                .refundedAmountMinor(0L)
                .currency(order.getCurrency())
                .paymentMode(order.getPaymentMode())
                .failureCode(res.status() == PaymentStatus.SUCCEEDED ? null : res.failureCode())
                .failureMessage(res.status() == PaymentStatus.SUCCEEDED ? null : res.failureMessage())
                .paidAt(res.paidAt())
                .build();
        return txRepository.save(tx);
    }

    public void transitionOrder(PaymentOrder order, PaymentStatus target, String failCode, String failMsg) {
        if (!order.getStatus().canTransitionTo(target)) {
            log.warn("[PAYMENT] Ignoring invalid state transition {} -> {} for order {}",
                    order.getStatus(), target, order.getId());
            return;
        }
        order.setStatus(target);
        if (target == PaymentStatus.SUCCEEDED) {
            order.setFailureCode(null);
            order.setFailureMessage(null);
        } else if (target == PaymentStatus.FAILED || target == PaymentStatus.CANCELLED) {
            order.setFailureCode(failCode);
            order.setFailureMessage(failMsg);
        }
        orderRepository.save(order);
    }

    private void ensureBillingProfile(UUID userId, String email) {
        if (billingProfileRepository.findByUserId(userId).isPresent()) {
            return;
        }
        try {
            billingProfileRepository.saveAndFlush(BillingProfile.builder()
                    .userId(userId)
                    .email(email)
                    .defaultProvider(PaymentProvider.RAZORPAY)
                    .billingCountry("IN")
                    .currency("INR")
                    .build());
        } catch (DataIntegrityViolationException ignoredConcurrentProfile) {
            // Concurrent user profile initialization already committed.
        }
    }

    private <T> T runRequiresNew(java.util.function.Supplier<T> supplier) {
        if (requiresNewTx != null) {
            return requiresNewTx.execute(status -> supplier.get());
        }
        return supplier.get();
    }

    private record ClaimedOrderResult(PaymentOrder order, boolean wasAlreadyAttempted) {}

    private String serializeMap(Map<String, Object> map) {
        try {
            return objectMapper.writeValueAsString(map);
        } catch (Exception ex) {
            return "{}";
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> deserializeMap(String json) {
        if (json == null || json.isBlank()) return Collections.emptyMap();
        try {
            return objectMapper.readValue(json, Map.class);
        } catch (Exception ex) {
            return Collections.emptyMap();
        }
    }

    public PaymentOrderResponse toOrderResponse(PaymentOrder order) {
        return new PaymentOrderResponse(
                order.getId(),
                order.getPlanCode(),
                order.getProvider(),
                order.getProviderOrderId(),
                order.getAmountMinor(),
                order.getCurrency(),
                order.getPaymentMode(),
                order.getPaymentMode() != PaymentMode.LIVE,
                order.getStatus(),
                deserializeMap(order.getCheckoutPayload()),
                order.getCreatedAt(),
                order.getExpiresAt()
        );
    }

    public PaymentTransactionResponse toTransactionResponse(PaymentTransaction tx) {
        String providerOrderId = orderRepository.findById(tx.getPaymentOrderId())
                .map(PaymentOrder::getProviderOrderId)
                .orElse(null);
        return new PaymentTransactionResponse(
                tx.getId(),
                tx.getPaymentOrderId(),
                tx.getUserId(),
                tx.getProvider(),
                providerOrderId,
                tx.getProviderPaymentId(),
                tx.getStatus(),
                tx.getRefundStatus(),
                tx.getAmountMinor(),
                tx.getRefundedAmountMinor(),
                tx.getCurrency(),
                tx.getPaymentMode(),
                tx.getFailureCode(),
                tx.getFailureMessage(),
                tx.getPaidAt(),
                tx.getCreatedAt()
        );
    }
}
