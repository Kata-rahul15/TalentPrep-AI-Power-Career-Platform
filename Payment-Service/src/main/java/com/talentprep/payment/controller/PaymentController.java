package com.talentprep.payment.controller;

import com.talentprep.payment.dto.request.CreatePaymentOrderRequest;
import com.talentprep.payment.dto.request.RefundRequest;
import com.talentprep.payment.dto.request.VerifyPaymentRequest;
import com.talentprep.payment.dto.response.*;
import com.talentprep.payment.entity.enums.PaymentStatus;
import com.talentprep.payment.security.AuthenticatedUser;
import com.talentprep.payment.security.GatewayIdentityHelper;
import com.talentprep.payment.service.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
public class PaymentController {

    private final PlanService planService;
    private final PaymentService paymentService;
    private final SubscriptionService subscriptionService;
    private final UsageIngestionService usageService;
    private final GatewayIdentityHelper identityHelper;

    public PaymentController(
            PlanService planService,
            PaymentService paymentService,
            SubscriptionService subscriptionService,
            UsageIngestionService usageService,
            GatewayIdentityHelper identityHelper) {
        this.planService = planService;
        this.paymentService = paymentService;
        this.subscriptionService = subscriptionService;
        this.usageService = usageService;
        this.identityHelper = identityHelper;
    }

    @GetMapping({"/api/payments/plans", "/api/billing/plans"})
    public ResponseEntity<Map<String, List<PlanResponse>>> getPlans() {
        return ResponseEntity.ok(Map.of("plans", planService.getActivePlans()));
    }

    @GetMapping({"/api/payments/config", "/api/billing/config"})
    public ResponseEntity<BillingConfigResponse> getBillingConfig() {
        return ResponseEntity.ok(paymentService.getBillingConfig());
    }

    @GetMapping({"/api/payments/billing", "/api/billing/overview", "/api/subscriptions/current"})
    public ResponseEntity<BillingOverviewResponse> getBillingOverview(HttpServletRequest request) {
        AuthenticatedUser user = identityHelper.requireUser(request);
        return ResponseEntity.ok(subscriptionService.getBillingOverview(user.userId()));
    }

    @PostMapping("/api/payments/orders")
    public ResponseEntity<PaymentOrderResponse> createOrder(
            HttpServletRequest httpRequest,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreatePaymentOrderRequest body) {
        AuthenticatedUser user = identityHelper.requireUser(httpRequest);
        PaymentOrderResponse order = paymentService.createOrder(user.userId(), user.email(), body, idempotencyKey);
        return ResponseEntity.status(HttpStatus.CREATED).body(order);
    }

    @PostMapping("/api/payments/verify")
    public ResponseEntity<PaymentVerificationResponse> verifyPayment(
            HttpServletRequest httpRequest,
            @Valid @RequestBody VerifyPaymentRequest body) {
        AuthenticatedUser user = identityHelper.requireUser(httpRequest);
        return ResponseEntity.ok(paymentService.verifyPayment(user.userId(), body));
    }

    @GetMapping("/api/payments/{paymentOrderId}")
    public ResponseEntity<PaymentOrderResponse> getOrder(
            HttpServletRequest httpRequest,
            @PathVariable UUID paymentOrderId) {
        AuthenticatedUser user = identityHelper.requireUser(httpRequest);
        return ResponseEntity.ok(paymentService.getOrder(user.userId(), paymentOrderId));
    }

    @PostMapping("/api/payments/{paymentOrderId}/cancel")
    public ResponseEntity<PaymentOrderResponse> cancelOrder(
            HttpServletRequest httpRequest,
            @PathVariable UUID paymentOrderId,
            @RequestBody(required = false) Map<String, Object> body) {
        AuthenticatedUser user = identityHelper.requireUser(httpRequest);
        String reason = body != null && body.get("reason") != null ? String.valueOf(body.get("reason")) : null;
        return ResponseEntity.ok(paymentService.cancelOrder(user.userId(), paymentOrderId, reason));
    }

    @PostMapping("/api/payments/{paymentOrderId}/reconcile")
    public ResponseEntity<PaymentOrderResponse> reconcileOrder(
            HttpServletRequest httpRequest,
            @PathVariable UUID paymentOrderId) {
        AuthenticatedUser user = identityHelper.requireUser(httpRequest);
        return ResponseEntity.ok(paymentService.reconcileSingleOrder(user.userId(), paymentOrderId));
    }

    @GetMapping({"/api/payments/history", "/api/billing/history"})
    public ResponseEntity<Page<PaymentTransactionResponse>> getPaymentHistory(
            HttpServletRequest httpRequest,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) PaymentStatus status) {
        AuthenticatedUser user = identityHelper.requireUser(httpRequest);
        return ResponseEntity.ok(paymentService.getUserHistory(
                user.userId(), status, PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)))));
    }

    @GetMapping({"/api/payments/usage", "/api/billing/usage"})
    public ResponseEntity<UsageSummaryResponse> getUsageSummary(HttpServletRequest httpRequest) {
        AuthenticatedUser user = identityHelper.requireUser(httpRequest);
        return ResponseEntity.ok(usageService.getUserUsageSummary(user.userId()));
    }

    @GetMapping({"/api/payments/usage/history", "/api/billing/usage/history"})
    public ResponseEntity<Page<AiUsageRecordResponse>> getUsageHistory(
            HttpServletRequest httpRequest,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String feature,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate) {
        AuthenticatedUser user = identityHelper.requireUser(httpRequest);
        return ResponseEntity.ok(usageService.getUserUsageHistory(
                user.userId(), feature, fromDate, toDate,
                PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)))));
    }

    @PostMapping({"/api/payments/subscriptions/cancel", "/api/subscriptions/cancel"})
    public ResponseEntity<BillingOverviewResponse> cancelSubscription(HttpServletRequest httpRequest) {
        AuthenticatedUser user = identityHelper.requireUser(httpRequest);
        return ResponseEntity.ok(subscriptionService.cancelMySubscription(user.userId()));
    }

    @PostMapping("/api/payments/refunds")
    public ResponseEntity<PaymentTransactionResponse> refundPayment(
            HttpServletRequest httpRequest,
            @Valid @RequestBody RefundRequest body) {
        AuthenticatedUser admin = identityHelper.requireAdmin(httpRequest);
        return ResponseEntity.ok(paymentService.refundTransaction(admin.userId(), admin.email(), body));
    }
}
