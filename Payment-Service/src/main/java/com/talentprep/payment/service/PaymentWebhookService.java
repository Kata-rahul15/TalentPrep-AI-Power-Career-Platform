package com.talentprep.payment.service;

import com.talentprep.payment.config.JobsProperties;
import com.talentprep.payment.entity.PaymentOrder;
import com.talentprep.payment.entity.WebhookEvent;
import com.talentprep.payment.entity.enums.PaymentProvider;
import com.talentprep.payment.entity.enums.PaymentStatus;
import com.talentprep.payment.entity.enums.RefundStatus;
import com.talentprep.payment.entity.enums.WebhookProcessingStatus;
import com.talentprep.payment.exception.PaymentException;
import com.talentprep.payment.provider.PaymentProviderFactory;
import com.talentprep.payment.provider.PaymentProviderStrategy;
import com.talentprep.payment.provider.model.ParsedWebhookEvent;
import com.talentprep.payment.provider.model.ProviderVerificationResult;
import com.talentprep.payment.provider.razorpay.RazorpaySignatureVerifier;
import com.talentprep.payment.repository.PaymentOrderRepository;
import com.talentprep.payment.repository.PaymentTransactionRepository;
import com.talentprep.payment.repository.WebhookEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

@Service
public class PaymentWebhookService {

    private static final Logger log = LoggerFactory.getLogger(PaymentWebhookService.class);

    private final PaymentProviderFactory providerFactory;
    private final WebhookEventRepository webhookRepository;
    private final PaymentOrderRepository orderRepository;
    private final PaymentTransactionRepository txRepository;
    private final PaymentService paymentService;
    private final SubscriptionService subscriptionService;
    private final RazorpaySignatureVerifier signatureVerifier;
    private final JobsProperties jobsProperties;
    private TransactionTemplate requiresNewTx;

    public PaymentWebhookService(
            PaymentProviderFactory providerFactory,
            WebhookEventRepository webhookRepository,
            PaymentOrderRepository orderRepository,
            PaymentTransactionRepository txRepository,
            PaymentService paymentService,
            SubscriptionService subscriptionService,
            RazorpaySignatureVerifier signatureVerifier,
            JobsProperties jobsProperties) {
        this.providerFactory = providerFactory;
        this.webhookRepository = webhookRepository;
        this.orderRepository = orderRepository;
        this.txRepository = txRepository;
        this.paymentService = paymentService;
        this.subscriptionService = subscriptionService;
        this.signatureVerifier = signatureVerifier;
        this.jobsProperties = jobsProperties;
    }

    @Autowired(required = false)
    public void setTransactionManager(PlatformTransactionManager transactionManager) {
        if (transactionManager != null) {
            TransactionTemplate rn = new TransactionTemplate(transactionManager);
            rn.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            this.requiresNewTx = rn;
        }
    }

    public WebhookProcessingStatus processWebhook(
            PaymentProvider provider,
            String rawPayload,
            String signatureHeader,
            String eventIdHeader) {

        PaymentProviderStrategy strategy = providerFactory.resolve(provider);
        ParsedWebhookEvent parsed = strategy.verifyAndParseWebhook(rawPayload, signatureHeader, eventIdHeader);

        if (!parsed.signatureValid()) {
            throw new PaymentException(HttpStatus.UNAUTHORIZED, "INVALID_WEBHOOK_SIGNATURE",
                    "Webhook signature verification failed.");
        }

        // TX1: Durably persist and atomically claim webhook event BEFORE executing business logic.
        ClaimResult claim;
        try {
            claim = runRequiresNew(() -> claimWebhookEvent(provider, rawPayload, parsed));
        } catch (DataIntegrityViolationException concurrentInsert) {
            // Another worker concurrently inserted and claimed the same (provider, providerEventId).
            claim = new ClaimResult(null, true);
        }
        if (claim.duplicate()) {
            log.info("[WEBHOOK] Duplicate or active webhook ignored provider={} eventId={}",
                    provider, parsed.providerEventId());
            return WebhookProcessingStatus.DUPLICATE;
        }

        WebhookEvent claimed = claim.event();
        return executeClaimedWebhook(claimed.getId(), provider, parsed);
    }

    public int retryScheduledWebhooks() {
        List<WebhookEvent> recoverable = webhookRepository.findRecoverableEvents(
                Instant.now(), PageRequest.of(0, 50));
        int processed = 0;
        for (WebhookEvent event : recoverable) {
            WebhookEvent claimed = runRequiresNew(() -> claimExistingForRetry(event.getId()));
            if (claimed == null) {
                continue;
            }
            PaymentProviderStrategy strategy = providerFactory.resolve(claimed.getProvider());
            ParsedWebhookEvent parsed = parseStoredEvent(strategy, claimed);
            WebhookProcessingStatus result = executeClaimedWebhook(claimed.getId(), claimed.getProvider(), parsed);
            if (result == WebhookProcessingStatus.PROCESSED) {
                processed++;
            }
        }
        return processed;
    }

    public WebhookEvent retryWebhookEventManually(UUID webhookEventId) {
        WebhookEvent claimed = runRequiresNew(() -> {
            WebhookEvent ev = webhookRepository.findByIdForUpdate(webhookEventId)
                    .orElseThrow(() -> new PaymentException(HttpStatus.NOT_FOUND, "WEBHOOK_EVENT_NOT_FOUND",
                            "Webhook event not found."));
            if (ev.getProcessingStatus() == WebhookProcessingStatus.PROCESSED) {
                return ev;
            }
            Instant now = Instant.now();
            ev.setProcessingStatus(WebhookProcessingStatus.PROCESSING);
            ev.setProcessingStartedAt(now);
            ev.setProcessingLeaseUntil(now.plusSeconds(jobsProperties.getWebhookProcessingLeaseSeconds()));
            ev.setLockedBy(jobsProperties.getInstanceId());
            ev.setNextAttemptAt(null);
            return webhookRepository.saveAndFlush(ev);
        });

        if (claimed.getProcessingStatus() == WebhookProcessingStatus.PROCESSED) {
            return claimed;
        }

        PaymentProviderStrategy strategy = providerFactory.resolve(claimed.getProvider());
        ParsedWebhookEvent parsed = parseStoredEvent(strategy, claimed);
        executeClaimedWebhook(claimed.getId(), claimed.getProvider(), parsed);
        return webhookRepository.findById(claimed.getId()).orElse(claimed);
    }

    private ClaimResult claimWebhookEvent(PaymentProvider provider, String rawPayload, ParsedWebhookEvent parsed) {
        Instant now = Instant.now();
        Instant leaseUntil = now.plusSeconds(jobsProperties.getWebhookProcessingLeaseSeconds());

        Optional<WebhookEvent> existingOpt = webhookRepository.findByProviderAndProviderEventIdForUpdate(
                provider, parsed.providerEventId());
        if (existingOpt.isPresent()) {
            WebhookEvent prior = existingOpt.get();
            if (prior.getProcessingStatus() == WebhookProcessingStatus.PROCESSED
                    || prior.getProcessingStatus() == WebhookProcessingStatus.IGNORED) {
                return new ClaimResult(null, true);
            }
            if (prior.getProcessingStatus() == WebhookProcessingStatus.PROCESSING
                    && prior.getProcessingLeaseUntil() != null
                    && prior.getProcessingLeaseUntil().isAfter(now)) {
                return new ClaimResult(null, true);
            }
            prior.setProcessingStatus(WebhookProcessingStatus.PROCESSING);
            prior.setProcessingStartedAt(now);
            prior.setProcessingLeaseUntil(leaseUntil);
            prior.setLockedBy(jobsProperties.getInstanceId());
            return new ClaimResult(webhookRepository.saveAndFlush(prior), false);
        }

        WebhookEvent created = WebhookEvent.builder()
                .provider(provider)
                .providerEventId(parsed.providerEventId())
                .eventType(parsed.eventType())
                .payloadHash(signatureVerifier.sha256Hex(rawPayload))
                .rawPayload(rawPayload)
                .processingStatus(WebhookProcessingStatus.PROCESSING)
                .processingStartedAt(now)
                .processingLeaseUntil(leaseUntil)
                .lockedBy(jobsProperties.getInstanceId())
                .attempts(0)
                .build();
        return new ClaimResult(webhookRepository.saveAndFlush(created), false);
    }

    private WebhookEvent claimExistingForRetry(UUID webhookId) {
        Instant now = Instant.now();
        Optional<WebhookEvent> opt = webhookRepository.findByIdForUpdate(webhookId);
        if (opt.isEmpty()) {
            return null;
        }
        WebhookEvent ev = opt.get();
        WebhookProcessingStatus st = ev.getProcessingStatus();
        boolean eligible = st == WebhookProcessingStatus.RECEIVED
                || (st == WebhookProcessingStatus.RETRY_SCHEDULED
                    && (ev.getNextAttemptAt() == null || !ev.getNextAttemptAt().isAfter(now)))
                || (st == WebhookProcessingStatus.PROCESSING
                    && (ev.getProcessingLeaseUntil() == null || !ev.getProcessingLeaseUntil().isAfter(now)));
        if (!eligible) {
            return null;
        }
        ev.setProcessingStatus(WebhookProcessingStatus.PROCESSING);
        ev.setProcessingStartedAt(now);
        ev.setProcessingLeaseUntil(now.plusSeconds(jobsProperties.getWebhookProcessingLeaseSeconds()));
        ev.setLockedBy(jobsProperties.getInstanceId());
        return webhookRepository.saveAndFlush(ev);
    }

    private WebhookProcessingStatus executeClaimedWebhook(
            UUID webhookEventId, PaymentProvider provider, ParsedWebhookEvent parsed) {
        try {
            // TX2: Isolated business transaction so rollback never loses durable webhook record.
            runRequiresNew(() -> {
                applyEvent(provider, parsed);
                return null;
            });

            // TX3: Commit PROCESSED state.
            runRequiresNew(() -> {
                WebhookEvent record = webhookRepository.findByIdForUpdate(webhookEventId).orElseThrow();
                record.setProcessingStatus(WebhookProcessingStatus.PROCESSED);
                record.setProcessedAt(Instant.now());
                record.setProcessingLeaseUntil(null);
                record.setLockedBy(null);
                record.setNextAttemptAt(null);
                record.setAttempts(record.getAttempts() + 1);
                record.setLastError(null);
                webhookRepository.save(record);
                return null;
            });
            return WebhookProcessingStatus.PROCESSED;
        } catch (Exception ex) {
            WebhookProcessingStatus finalStatus = runRequiresNew(() -> {
                WebhookEvent record = webhookRepository.findByIdForUpdate(webhookEventId).orElseThrow();
                int attempts = record.getAttempts() + 1;
                record.setAttempts(attempts);
                record.setLastError(truncateError(ex.getMessage()));
                record.setProcessingLeaseUntil(null);
                record.setLockedBy(null);

                boolean permanentValidationError = ex instanceof PaymentException pex
                        && (pex.getStatus() == HttpStatus.BAD_REQUEST || pex.getStatus() == HttpStatus.UNPROCESSABLE_CONTENT);

                if (permanentValidationError || attempts >= jobsProperties.getWebhookMaxAttempts()) {
                    record.setProcessingStatus(WebhookProcessingStatus.FAILED);
                    record.setNextAttemptAt(null);
                } else {
                    long delaySeconds = computeExponentialBackoffSeconds(attempts);
                    record.setProcessingStatus(WebhookProcessingStatus.RETRY_SCHEDULED);
                    record.setNextAttemptAt(Instant.now().plusSeconds(delaySeconds));
                }
                webhookRepository.save(record);
                return record.getProcessingStatus();
            });
            log.warn("[WEBHOOK] Processing deferred/failed provider={} eventId={} status={} err={}",
                    provider, parsed.providerEventId(), finalStatus, ex.getMessage());
            return finalStatus;
        }
    }

    private long computeExponentialBackoffSeconds(int attempts) {
        long base = Math.max(5L, jobsProperties.getWebhookRetryBaseSeconds());
        long max = Math.max(base, jobsProperties.getWebhookRetryMaxSeconds());
        int shift = Math.min(10, Math.max(0, attempts - 1));
        long raw = base * (1L << shift);
        return Math.min(max, raw);
    }

    private String truncateError(String msg) {
        if (msg == null) return "Unknown webhook processing error";
        return msg.length() > 1000 ? msg.substring(0, 1000) : msg;
    }

    private <T> T runRequiresNew(Supplier<T> supplier) {
        if (requiresNewTx != null) {
            return requiresNewTx.execute(status -> supplier.get());
        }
        return supplier.get();
    }

    private record ClaimResult(WebhookEvent event, boolean duplicate) {}

    private ParsedWebhookEvent parseStoredEvent(PaymentProviderStrategy strategy, WebhookEvent event) {
        // Already signature-verified when persisted; re-parse without failing on header absence.
        try {
            return strategy.verifyAndParseWebhook(event.getRawPayload(), null, event.getProviderEventId());
        } catch (Exception ex) {
            throw new IllegalStateException("Cannot re-parse stored webhook event " + event.getId(), ex);
        }
    }

    private void applyEvent(PaymentProvider provider, ParsedWebhookEvent parsed) {
        if (parsed.targetRefundStatus() != null && parsed.providerPaymentId() != null) {
            txRepository.findByProviderAndProviderPaymentId(provider, parsed.providerPaymentId()).ifPresent(tx -> {
                tx.setRefundStatus(parsed.targetRefundStatus());
                if (parsed.providerRefundId() != null) {
                    tx.setProviderRefundId(parsed.providerRefundId());
                }
                if (parsed.targetRefundStatus() == RefundStatus.REFUNDED) {
                    long refunded = parsed.amountMinor() != null ? parsed.amountMinor() : tx.getAmountMinor();
                    tx.setRefundedAmountMinor(refunded);
                    tx.setRefundedAt(Instant.now());
                    if (refunded >= tx.getAmountMinor()) {
                        subscriptionService.revokeByPaymentOrderIfActive(
                                tx.getPaymentOrderId(),
                                tx.getUserId(),
                                "webhook-system",
                                "Full refund webhook received (" + parsed.providerEventId() + ")");
                    }
                }
                txRepository.save(tx);
            });
            return;
        }

        if (parsed.providerOrderId() == null || parsed.targetPaymentStatus() == null) {
            return;
        }

        PaymentOrder order = orderRepository.findByProviderAndProviderOrderIdForUpdate(provider, parsed.providerOrderId())
                .orElseThrow(() -> new PaymentException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND",
                        "Order not found for webhook providerOrderId=" + parsed.providerOrderId()));

        if (parsed.targetPaymentStatus() == PaymentStatus.SUCCEEDED) {
            if (parsed.amountMinor() != null && !parsed.amountMinor().equals(order.getAmountMinor())) {
                throw new PaymentException(HttpStatus.UNPROCESSABLE_CONTENT, "AMOUNT_MISMATCH",
                        "Webhook captured amount does not match local order amount.");
            }
            if (parsed.currency() != null && !parsed.currency().equalsIgnoreCase(order.getCurrency())) {
                throw new PaymentException(HttpStatus.UNPROCESSABLE_CONTENT, "CURRENCY_MISMATCH",
                        "Webhook currency does not match local order currency.");
            }
        }

        // Prevent late FAILED webhook from overwriting already SUCCEEDED or CANCELLED order.
        if (!order.getStatus().canTransitionTo(parsed.targetPaymentStatus())) {
            log.info("[WEBHOOK] Ignoring out-of-order transition {} -> {} for order {}",
                    order.getStatus(), parsed.targetPaymentStatus(), order.getId());
            return;
        }

        ProviderVerificationResult verification = new ProviderVerificationResult(
                true,
                parsed.targetPaymentStatus(),
                order.getProviderOrderId(),
                parsed.providerPaymentId(),
                parsed.amountMinor() != null ? parsed.amountMinor() : order.getAmountMinor(),
                parsed.currency() != null ? parsed.currency() : order.getCurrency(),
                parsed.failureCode(),
                parsed.failureMessage(),
                parsed.targetPaymentStatus() == PaymentStatus.SUCCEEDED ? Instant.now() : null
        );
        paymentService.upsertTransaction(order, verification, null);
        paymentService.transitionOrder(order, parsed.targetPaymentStatus(), parsed.failureCode(), parsed.failureMessage());

        if (order.getStatus() == PaymentStatus.SUCCEEDED) {
            subscriptionService.activateFromPaidOrder(order);
        }
    }
}
