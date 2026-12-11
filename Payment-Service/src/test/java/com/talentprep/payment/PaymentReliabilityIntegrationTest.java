package com.talentprep.payment;

import com.sun.net.httpserver.HttpServer;
import com.talentprep.payment.config.RazorpayProperties;
import com.talentprep.payment.dto.internal.FinalizeQuotaRequest;
import com.talentprep.payment.dto.internal.ReserveQuotaRequest;
import com.talentprep.payment.dto.request.CreatePaymentOrderRequest;
import com.talentprep.payment.dto.request.VerifyPaymentRequest;
import com.talentprep.payment.dto.response.PaymentOrderResponse;
import com.talentprep.payment.dto.response.PaymentTransactionResponse;
import com.talentprep.payment.dto.response.PaymentVerificationResponse;
import com.talentprep.payment.entity.PaymentOrder;
import com.talentprep.payment.entity.PaymentTransaction;
import com.talentprep.payment.entity.Subscription;
import com.talentprep.payment.entity.WebhookEvent;
import com.talentprep.payment.entity.enums.*;
import com.talentprep.payment.exception.PaymentException;
import com.talentprep.payment.provider.razorpay.RazorpayGatewayClient;
import com.talentprep.payment.provider.razorpay.RazorpaySignatureVerifier;
import com.talentprep.payment.repository.*;
import com.talentprep.payment.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class PaymentReliabilityIntegrationTest {

    @Autowired private PaymentService paymentService;
    @Autowired private PaymentWebhookService webhookService;
    @Autowired private ReconciliationService reconciliationService;
    @Autowired private SubscriptionService subscriptionService;
    @Autowired private QuotaService quotaService;
    @Autowired private PaymentOrderRepository orderRepository;
    @Autowired private PaymentTransactionRepository txRepository;
    @Autowired private SubscriptionRepository subscriptionRepository;
    @Autowired private WebhookEventRepository webhookRepository;
    @Autowired private OutboxEventRepository outboxRepository;
    @Autowired private RazorpaySignatureVerifier signatureVerifier;

    @Test
    void initiatesAsPendingCancelsOnDismissWithoutDuplicatesAndUpgradesOnDelayedWebhook() {
        UUID userId = UUID.randomUUID();
        String idempKey = "cancel-flow-" + UUID.randomUUID();

        // 1. Payment initiated -> PENDING order and single PENDING transaction in Payment History
        PaymentOrderResponse initiated = paymentService.createOrder(
                userId, "cancel@talentprep.io",
                new CreatePaymentOrderRequest(PlanCode.PRO, PaymentProvider.DUMMY), idempKey);
        assertThat(initiated.status()).isEqualTo(PaymentStatus.PENDING);

        Page<PaymentTransactionResponse> historyBeforeDismiss =
                paymentService.getUserHistory(userId, null, PageRequest.of(0, 10));
        assertThat(historyBeforeDismiss.getTotalElements()).isEqualTo(1);
        assertThat(historyBeforeDismiss.getContent().get(0).status()).isEqualTo(PaymentStatus.PENDING);

        // 2. Checkout dismissed -> verified with provider -> transitioned to CANCELLED cleanly
        PaymentOrderResponse cancelled = paymentService.cancelOrder(
                userId, initiated.paymentOrderId(), "Checkout dismissed by user");
        assertThat(cancelled.status()).isEqualTo(PaymentStatus.CANCELLED);
        assertThat(subscriptionService.getEffectiveEntitlement(userId).planCode()).isEqualTo(PlanCode.FREE);

        Page<PaymentTransactionResponse> historyAfterDismiss =
                paymentService.getUserHistory(userId, null, PageRequest.of(0, 10));
        assertThat(historyAfterDismiss.getTotalElements()).isEqualTo(1);
        assertThat(historyAfterDismiss.getContent().get(0).status()).isEqualTo(PaymentStatus.CANCELLED);

        // 3. Cancel called again or after SUCCEEDED never creates duplicates; delayed webhook rescues payment
        String capturedPayload = String.format(
                "{\"event\":\"payment.captured\",\"providerOrderId\":\"%s\",\"providerPaymentId\":\"pay_delayed_%s\",\"amountMinor\":49900,\"currency\":\"INR\"}",
                initiated.providerOrderId(), UUID.randomUUID().toString().substring(0, 8));
        WebhookProcessingStatus delayedStatus = webhookService.processWebhook(
                PaymentProvider.DUMMY, capturedPayload, "valid", "evt_delayed_" + UUID.randomUUID());
        assertThat(delayedStatus).isEqualTo(WebhookProcessingStatus.PROCESSED);

        // Order and single transaction upgraded cleanly from CANCELLED -> SUCCEEDED; subscription active
        assertThat(paymentService.getOrder(userId, initiated.paymentOrderId()).status())
                .isEqualTo(PaymentStatus.SUCCEEDED);
        Page<PaymentTransactionResponse> historyAfterDelayedWebhook =
                paymentService.getUserHistory(userId, null, PageRequest.of(0, 10));
        assertThat(historyAfterDelayedWebhook.getTotalElements()).isEqualTo(1);
        assertThat(historyAfterDelayedWebhook.getContent().get(0).status()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(historyAfterDelayedWebhook.getContent().get(0).failureMessage()).isNull();
        assertThat(subscriptionService.getEffectiveEntitlement(userId).planCode()).isEqualTo(PlanCode.PRO);

        // Late dismissal callback after SUCCEEDED must NEVER overwrite SUCCEEDED with CANCELLED
        PaymentOrderResponse lateDismiss = paymentService.cancelOrder(
                userId, initiated.paymentOrderId(), "Stale dismiss tab");
        assertThat(lateDismiss.status()).isEqualTo(PaymentStatus.SUCCEEDED);
    }

    @Test
    void cancelRescuesCapturedPaymentAndRetainsPendingOnUncertainOutcome() {
        // Case A: Razorpay already captured payment just before modal dismissal
        UUID userCaptured = UUID.randomUUID();
        PaymentOrderResponse paidOrder = paymentService.createOrder(
                userCaptured, "rescued@talentprep.io",
                new CreatePaymentOrderRequest(PlanCode.PRO, PaymentProvider.DUMMY),
                "rescue-" + UUID.randomUUID());
        PaymentOrder dbPaid = orderRepository.findById(paidOrder.paymentOrderId()).orElseThrow();
        dbPaid.setProviderOrderId("order_dummy_succeed_" + UUID.randomUUID().toString().substring(0, 8));
        orderRepository.save(dbPaid);

        PaymentOrderResponse cancelResult = paymentService.cancelOrder(userCaptured, paidOrder.paymentOrderId(), "Closed modal");
        assertThat(cancelResult.status()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(subscriptionService.getEffectiveEntitlement(userCaptured).planCode()).isEqualTo(PlanCode.PRO);

        // Case B: Payment is authorized/processing (uncertain) -> dismissal keeps PROCESSING, not CANCELLED
        UUID userProcessing = UUID.randomUUID();
        PaymentOrderResponse processingOrder = paymentService.createOrder(
                userProcessing, "proc@talentprep.io",
                new CreatePaymentOrderRequest(PlanCode.PRO, PaymentProvider.DUMMY),
                "proc-" + UUID.randomUUID());
        PaymentOrder dbProc = orderRepository.findById(processingOrder.paymentOrderId()).orElseThrow();
        dbProc.setProviderOrderId("order_dummy_processing_" + UUID.randomUUID().toString().substring(0, 8));
        orderRepository.save(dbProc);

        PaymentOrderResponse cancelProc = paymentService.cancelOrder(userProcessing, processingOrder.paymentOrderId(), "Closed modal");
        assertThat(cancelProc.status()).isEqualTo(PaymentStatus.PROCESSING);
        assertThat(subscriptionService.getEffectiveEntitlement(userProcessing).planCode()).isEqualTo(PlanCode.FREE);
    }

    @Test
    void concurrentDoubleClickOrderCreationIsStrictlyIdempotent() throws Exception {
        UUID userId = UUID.randomUUID();
        String idempKey = "dblclick-" + UUID.randomUUID();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch startGate = new CountDownLatch(1);

        List<Future<PaymentOrderResponse>> futures = new java.util.ArrayList<>();
        for (int i = 0; i < 4; i++) {
            futures.add(pool.submit(() -> {
                startGate.await(5, TimeUnit.SECONDS);
                return paymentService.createOrder(
                        userId, "dbl@talentprep.io",
                        new CreatePaymentOrderRequest(PlanCode.PRO, PaymentProvider.DUMMY), idempKey);
            }));
        }
        startGate.countDown();

        List<PaymentOrderResponse> responses = new java.util.ArrayList<>();
        for (Future<PaymentOrderResponse> f : futures) {
            responses.add(f.get(15, TimeUnit.SECONDS));
        }
        pool.shutdownNow();

        assertThat(responses).hasSize(4);
        assertThat(responses.stream().map(PaymentOrderResponse::paymentOrderId).distinct().count()).isEqualTo(1);
        assertThat(responses.stream().map(PaymentOrderResponse::providerOrderId).distinct().count()).isEqualTo(1);
        assertThat(txRepository.findAllByPaymentOrderId(responses.get(0).paymentOrderId())).hasSize(1);
    }

    @Test
    void timeoutDuringOrderCreationRecoversViaReceiptWithoutCreatingDuplicateOrder() {
        UUID userId = UUID.randomUUID();
        String idempKey = "timeout_once-" + UUID.randomUUID();

        // First call fails with simulated timeout after provider created the order
        assertThatThrownBy(() -> paymentService.createOrder(
                userId, "timeout@talentprep.io",
                new CreatePaymentOrderRequest(PlanCode.PRO, PaymentProvider.DUMMY), idempKey))
                .isInstanceOf(PaymentException.class);

        // Retry with same idempotency key reconciles via saved receipt and recovers exact providerOrderId
        PaymentOrderResponse recovered = paymentService.createOrder(
                userId, "timeout@talentprep.io",
                new CreatePaymentOrderRequest(PlanCode.PRO, PaymentProvider.DUMMY), idempKey);
        assertThat(recovered.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(recovered.providerOrderId()).startsWith("order_dummy_");
    }

    @Test
    void concurrentAndDuplicateWebhooksNeverDoubleActivateOrDoubleCreditQuotas() throws Exception {
        UUID userId = UUID.randomUUID();
        PaymentOrderResponse order = paymentService.createOrder(
                userId, "whconc@talentprep.io",
                new CreatePaymentOrderRequest(PlanCode.PRO_PLUS, PaymentProvider.DUMMY),
                "wh-conc-" + UUID.randomUUID());

        // Consume 1 quota beforehand so we verify quota limit upgrades cleanly once without resetting consumed usage
        var res = quotaService.reserveQuota(new ReserveQuotaRequest(userId, FeatureKey.RESUME_UPLOAD, "pre-use", "res-1", 15));
        quotaService.consumeQuota(new FinalizeQuotaRequest(res.reservationId(), "res-1", null));

        String sharedEventId = "evt_concurrent_" + UUID.randomUUID();
        String paymentId = "pay_conc_" + UUID.randomUUID().toString().substring(0, 8);
        String capturedPayload = String.format(
                "{\"event\":\"payment.captured\",\"providerOrderId\":\"%s\",\"providerPaymentId\":\"%s\",\"amountMinor\":99900,\"currency\":\"INR\"}",
                order.providerOrderId(), paymentId);

        ExecutorService pool = Executors.newFixedThreadPool(3);
        CountDownLatch gate = new CountDownLatch(1);
        List<Future<WebhookProcessingStatus>> results = new java.util.ArrayList<>();
        for (int i = 0; i < 3; i++) {
            results.add(pool.submit(() -> {
                gate.await(5, TimeUnit.SECONDS);
                return webhookService.processWebhook(PaymentProvider.DUMMY, capturedPayload, "valid", sharedEventId);
            }));
        }
        gate.countDown();
        List<WebhookProcessingStatus> statuses = new java.util.ArrayList<>();
        for (Future<WebhookProcessingStatus> f : results) {
            statuses.add(f.get(15, TimeUnit.SECONDS));
        }
        pool.shutdownNow();

        assertThat(statuses.stream().filter(s -> s == WebhookProcessingStatus.PROCESSED).count()).isEqualTo(1);
        assertThat(statuses.stream().filter(s -> s == WebhookProcessingStatus.DUPLICATE).count()).isEqualTo(2);

        // Second distinct webhook event (order.paid) for the same payment also must not create duplicate subscription
        String orderPaidPayload = String.format(
                "{\"event\":\"order.paid\",\"providerOrderId\":\"%s\",\"providerPaymentId\":\"%s\",\"amountMinor\":99900,\"currency\":\"INR\"}",
                order.providerOrderId(), paymentId);
        WebhookProcessingStatus secondEventStatus = webhookService.processWebhook(
                PaymentProvider.DUMMY, orderPaidPayload, "valid", "evt_order_paid_" + UUID.randomUUID());
        assertThat(secondEventStatus).isEqualTo(WebhookProcessingStatus.PROCESSED);

        // Also send direct verifyPayment callback
        PaymentVerificationResponse verified = paymentService.verifyPayment(userId, new VerifyPaymentRequest(
                order.paymentOrderId(), PaymentProvider.DUMMY, order.providerOrderId(), paymentId, "valid_sig"));
        assertThat(verified.status()).isEqualTo(PaymentStatus.SUCCEEDED);

        List<Subscription> orderSubs = subscriptionRepository.findAllByUserIdOrderByCreatedAtDesc(userId).stream()
                .filter(s -> order.paymentOrderId().equals(s.getPaymentOrderId()))
                .toList();
        assertThat(orderSubs).hasSize(1);

        var overview = subscriptionService.getBillingOverview(userId);
        assertThat(overview.planCode()).isEqualTo(PlanCode.PRO_PLUS);
        var resumeQuota = overview.quotas().stream()
                .filter(q -> q.featureKey() == FeatureKey.RESUME_UPLOAD).findFirst().orElseThrow();
        assertThat(resumeQuota.limit()).isEqualTo(50);
        assertThat(resumeQuota.consumed()).isEqualTo(1);
        assertThat(resumeQuota.remaining()).isEqualTo(49);

        long subOutboxEvents = outboxRepository.findAll().stream()
                .filter(e -> ("sub-act-" + order.paymentOrderId()).equals(e.getEventId()))
                .count();
        assertThat(subOutboxEvents).isEqualTo(1);
    }

    @Test
    void internalWebhookRetryCrashLeaseRecoveryAndManualRetryWork() {
        UUID userId = UUID.randomUUID();
        String missingOrderId = "order_dummy_delayed_" + UUID.randomUUID().toString().substring(0, 8);
        String eventId = "evt_retry_" + UUID.randomUUID();
        String payload = String.format(
                "{\"event\":\"payment.captured\",\"providerOrderId\":\"%s\",\"providerPaymentId\":\"pay_retry_%s\",\"amountMinor\":49900,\"currency\":\"INR\"}",
                missingOrderId, UUID.randomUUID().toString().substring(0, 8));

        // 1. Simulate processing failure (order not yet visible when webhook arrives) -> durably stored as RETRY_SCHEDULED
        WebhookProcessingStatus initial = webhookService.processWebhook(PaymentProvider.DUMMY, payload, "valid", eventId);
        assertThat(initial).isEqualTo(WebhookProcessingStatus.RETRY_SCHEDULED);

        WebhookEvent stored = webhookRepository.findByProviderAndProviderEventId(PaymentProvider.DUMMY, eventId).orElseThrow();
        assertThat(stored.getAttempts()).isEqualTo(1);
        assertThat(stored.getNextAttemptAt()).isAfter(Instant.now().minusSeconds(5));

        // 2. Simulate service crash mid-processing while status is PROCESSING with expired lease
        PaymentOrderResponse createdOrder = paymentService.createOrder(
                userId, "crash@talentprep.io",
                new CreatePaymentOrderRequest(PlanCode.PRO, PaymentProvider.DUMMY),
                "crash-" + UUID.randomUUID());
        PaymentOrder dbOrder = orderRepository.findById(createdOrder.paymentOrderId()).orElseThrow();
        dbOrder.setProviderOrderId(missingOrderId);
        orderRepository.save(dbOrder);

        stored.setProcessingStatus(WebhookProcessingStatus.PROCESSING);
        stored.setProcessingLeaseUntil(Instant.now().minusSeconds(60));
        stored.setLockedBy("crashed-pod");
        webhookRepository.save(stored);

        // 3. Startup / scheduled recovery reclaims expired PROCESSING lease and activates subscription
        int recoveredCount = webhookService.retryScheduledWebhooks();
        assertThat(recoveredCount).isGreaterThanOrEqualTo(1);
        WebhookEvent recovered = webhookRepository.findById(stored.getId()).orElseThrow();
        assertThat(recovered.getProcessingStatus()).isEqualTo(WebhookProcessingStatus.PROCESSED);
        assertThat(subscriptionService.getEffectiveEntitlement(userId).planCode()).isEqualTo(PlanCode.PRO);

        // 4. Permanently FAILED webhook event can be manually retried once blocking issue is fixed
        String failedEvtId = "evt_perm_fail_" + UUID.randomUUID();
        String lateOrderId = "order_dummy_manual_" + UUID.randomUUID().toString().substring(0, 8);
        String permFailPayload = String.format(
                "{\"event\":\"payment.captured\",\"providerOrderId\":\"%s\",\"providerPaymentId\":\"pay_man_%s\",\"amountMinor\":49900,\"currency\":\"INR\"}",
                lateOrderId, UUID.randomUUID().toString().substring(0, 8));
        WebhookEvent manualEvt = webhookRepository.save(WebhookEvent.builder()
                .provider(PaymentProvider.DUMMY)
                .providerEventId(failedEvtId)
                .eventType("payment.captured")
                .payloadHash(signatureVerifier.sha256Hex(permFailPayload))
                .rawPayload(permFailPayload)
                .processingStatus(WebhookProcessingStatus.FAILED)
                .attempts(5)
                .lastError("Simulated terminal failure")
                .build());

        UUID manualUser = UUID.randomUUID();
        PaymentOrderResponse manOrder = paymentService.createOrder(
                manualUser, "manual@talentprep.io",
                new CreatePaymentOrderRequest(PlanCode.PRO, PaymentProvider.DUMMY),
                "man-" + UUID.randomUUID());
        PaymentOrder dbMan = orderRepository.findById(manOrder.paymentOrderId()).orElseThrow();
        dbMan.setProviderOrderId(lateOrderId);
        orderRepository.save(dbMan);

        WebhookEvent afterManual = webhookService.retryWebhookEventManually(manualEvt.getId());
        assertThat(afterManual.getProcessingStatus()).isEqualTo(WebhookProcessingStatus.PROCESSED);
        assertThat(subscriptionService.getEffectiveEntitlement(manualUser).planCode()).isEqualTo(PlanCode.PRO);
    }

    @Test
    void expiredOrdersCheckProviderBeforeCancellingAndReconcileUncertainStates() {
        UUID userExpired = UUID.randomUUID();
        PaymentOrderResponse abandoned = paymentService.createOrder(
                userExpired, "exp@talentprep.io",
                new CreatePaymentOrderRequest(PlanCode.PRO, PaymentProvider.DUMMY),
                "exp-" + UUID.randomUUID());
        PaymentOrder dbAbandoned = orderRepository.findById(abandoned.paymentOrderId()).orElseThrow();
        dbAbandoned.setExpiresAt(Instant.now().minusSeconds(120));
        orderRepository.save(dbAbandoned);

        UUID userPaidLate = UUID.randomUUID();
        PaymentOrderResponse paidLate = paymentService.createOrder(
                userPaidLate, "exp2@talentprep.io",
                new CreatePaymentOrderRequest(PlanCode.PRO, PaymentProvider.DUMMY),
                "exp2-" + UUID.randomUUID());
        PaymentOrder dbPaidLate = orderRepository.findById(paidLate.paymentOrderId()).orElseThrow();
        dbPaidLate.setProviderOrderId("order_dummy_paid_" + UUID.randomUUID().toString().substring(0, 8));
        dbPaidLate.setExpiresAt(Instant.now().minusSeconds(120));
        orderRepository.save(dbPaidLate);

        int resolved = reconciliationService.expireStaleCreatedOrders();
        assertThat(resolved).isGreaterThanOrEqualTo(2);

        assertThat(paymentService.getOrder(userExpired, abandoned.paymentOrderId()).status())
                .isEqualTo(PaymentStatus.CANCELLED);
        assertThat(paymentService.getOrder(userPaidLate, paidLate.paymentOrderId()).status())
                .isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(subscriptionService.getEffectiveEntitlement(userPaidLate).planCode()).isEqualTo(PlanCode.PRO);
    }

    @Test
    void razorpayHttpClientRetriesTransientErrorsReconcilesTimeoutsByReceiptAndNeverRetries400() throws Exception {
        AtomicInteger createOrderCalls = new AtomicInteger(0);
        AtomicInteger receiptLookupCalls = new AtomicInteger(0);
        AtomicInteger badRequestCalls = new AtomicInteger(0);

        HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
        server.setExecutor(Executors.newFixedThreadPool(4));
        server.createContext("/v1/orders", exchange -> {
            String query = exchange.getRequestURI().getQuery();
            if ("GET".equalsIgnoreCase(exchange.getRequestMethod()) && query != null && query.contains("receipt=")) {
                receiptLookupCalls.incrementAndGet();
                String body = "{\"entity\":\"collection\",\"count\":1,\"items\":[{\"id\":\"order_rzp_recovered_1\",\"receipt\":\"tp_timeout_123\",\"amount\":49900,\"currency\":\"INR\"}]}";
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                try (OutputStream os = exchange.getResponseBody()) { os.write(bytes); }
                return;
            }
            String reqBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (reqBody.contains("tp_bad_req")) {
                badRequestCalls.incrementAndGet();
                byte[] bytes = "{\"error\":{\"description\":\"Bad amount\"}}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(400, bytes.length);
                try (OutputStream os = exchange.getResponseBody()) { os.write(bytes); }
                return;
            }
            createOrderCalls.incrementAndGet();
            // Sleep well beyond readTimeoutMs so ResourceAccessException triggers receipt lookup recovery
            try { Thread.sleep(900); } catch (InterruptedException ignored) {}
            byte[] bytes = "{\"id\":\"order_rzp_recovered_1\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) { os.write(bytes); }
        });
        server.start();

        try {
            RazorpayProperties props = new RazorpayProperties();
            props.setEnabled(true);
            props.setMode(PaymentMode.TEST);
            props.setKeyId("rzp_test_key");
            props.setKeySecret("rzp_test_secret");
            props.setBaseUrl("http://localhost:" + server.getAddress().getPort() + "/v1");
            props.getRetry().setMaxAttempts(3);
            props.getRetry().setBaseDelayMs(50);
            props.getRetry().setMaxDelayMs(100);

            SimpleClientHttpRequestFactory rf = new SimpleClientHttpRequestFactory();
            rf.setConnectTimeout(1000);
            rf.setReadTimeout(400);
            RestClient rc = RestClient.builder().baseUrl(props.getBaseUrl()).requestFactory(rf).build();

            RazorpayGatewayClient client = new RazorpayGatewayClient(rc, props);

            // 1. Read timeout triggers receipt reconciliation and returns existing Razorpay order WITHOUT calling POST /orders again
            Map<String, Object> recovered = client.createOrder(Map.of(
                    "amount", 49900, "currency", "INR", "receipt", "tp_timeout_123"));
            assertThat(recovered.get("id")).isEqualTo("order_rzp_recovered_1");
            assertThat(createOrderCalls.get()).isEqualTo(1);
            assertThat(receiptLookupCalls.get()).isEqualTo(1);

            // 2. Permanent 400 validation error fails immediately without retry
            assertThatThrownBy(() -> client.createOrder(Map.of(
                    "amount", -1, "currency", "INR", "receipt", "tp_bad_req")))
                    .isInstanceOf(PaymentException.class);
            assertThat(badRequestCalls.get()).isEqualTo(1);
        } finally {
            server.stop(0);
        }
    }
}
