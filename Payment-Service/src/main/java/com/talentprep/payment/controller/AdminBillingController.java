package com.talentprep.payment.controller;

import com.talentprep.payment.dto.request.AdminSubscriptionActionRequest;
import com.talentprep.payment.dto.request.AdminSubscriptionGrantRequest;
import com.talentprep.payment.dto.request.AdminUpdatePlanRequest;
import com.talentprep.payment.dto.response.AiUsageRecordResponse;
import com.talentprep.payment.dto.response.PaymentTransactionResponse;
import com.talentprep.payment.dto.response.PlanResponse;
import com.talentprep.payment.entity.AdminAuditLog;
import com.talentprep.payment.entity.ScheduledJobExecution;
import com.talentprep.payment.entity.Subscription;
import com.talentprep.payment.entity.WebhookEvent;
import com.talentprep.payment.entity.enums.PaymentMode;
import com.talentprep.payment.entity.enums.PaymentStatus;
import com.talentprep.payment.entity.enums.PlanCode;
import com.talentprep.payment.entity.enums.SubscriptionSource;
import com.talentprep.payment.entity.enums.SubscriptionStatus;
import com.talentprep.payment.security.AuthenticatedUser;
import com.talentprep.payment.security.GatewayIdentityHelper;
import com.talentprep.payment.service.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/billing")
public class AdminBillingController {

    private final AdminBillingService adminService;
    private final SubscriptionService subscriptionService;
    private final PlanService planService;
    private final OutboxService outboxService;
    private final UsageIngestionService usageService;
    private final UsageJobSchedulingService usageJobSchedulingService;
    private final ReconciliationService reconciliationService;
    private final PaymentWebhookService webhookService;
    private final GatewayIdentityHelper identityHelper;

    public AdminBillingController(
            AdminBillingService adminService,
            SubscriptionService subscriptionService,
            PlanService planService,
            OutboxService outboxService,
            UsageIngestionService usageService,
            UsageJobSchedulingService usageJobSchedulingService,
            ReconciliationService reconciliationService,
            PaymentWebhookService webhookService,
            GatewayIdentityHelper identityHelper) {
        this.adminService = adminService;
        this.subscriptionService = subscriptionService;
        this.planService = planService;
        this.outboxService = outboxService;
        this.usageService = usageService;
        this.usageJobSchedulingService = usageJobSchedulingService;
        this.reconciliationService = reconciliationService;
        this.webhookService = webhookService;
        this.identityHelper = identityHelper;
    }

    @GetMapping("/overview")
    public ResponseEntity<Map<String, Object>> getOverview(HttpServletRequest req) {
        identityHelper.requireAdmin(req);
        return ResponseEntity.ok(adminService.getOverview());
    }

    @GetMapping("/users")
    public ResponseEntity<List<Map<String, Object>>> searchUsers(
            HttpServletRequest req,
            @RequestParam(defaultValue = "") String query) {
        identityHelper.requireAdmin(req);
        return ResponseEntity.ok(adminService.searchUsers(query));
    }

    @GetMapping("/users/{userId}")
    public ResponseEntity<Map<String, Object>> getUserDetail(
            HttpServletRequest req,
            @PathVariable UUID userId) {
        identityHelper.requireAdmin(req);
        return ResponseEntity.ok(adminService.getUserBillingDetail(userId));
    }

    @PostMapping("/subscriptions/grant")
    public ResponseEntity<Subscription> grantSubscription(
            HttpServletRequest req,
            @Valid @RequestBody AdminSubscriptionGrantRequest body) {
        AuthenticatedUser admin = identityHelper.requireAdmin(req);
        return ResponseEntity.ok(subscriptionService.grantByAdmin(admin.userId(), admin.email(), body));
    }

    @PostMapping("/subscriptions/{subscriptionId}/extend")
    public ResponseEntity<Subscription> extendSubscription(
            HttpServletRequest req,
            @PathVariable UUID subscriptionId,
            @Valid @RequestBody AdminSubscriptionActionRequest body) {
        AuthenticatedUser admin = identityHelper.requireAdmin(req);
        return ResponseEntity.ok(subscriptionService.extendSubscription(subscriptionId, admin.userId(), admin.email(), body));
    }

    @PostMapping("/subscriptions/{subscriptionId}/revoke")
    public ResponseEntity<Subscription> revokeSubscription(
            HttpServletRequest req,
            @PathVariable UUID subscriptionId,
            @Valid @RequestBody AdminSubscriptionActionRequest body) {
        AuthenticatedUser admin = identityHelper.requireAdmin(req);
        return ResponseEntity.ok(subscriptionService.revokeSubscription(subscriptionId, admin.userId(), admin.email(), body.reason()));
    }

    @GetMapping("/subscriptions")
    public ResponseEntity<Page<Subscription>> listSubscriptions(
            HttpServletRequest req,
            @RequestParam(required = false) SubscriptionStatus status,
            @RequestParam(required = false) PlanCode planCode,
            @RequestParam(required = false) SubscriptionSource source,
            @RequestParam(required = false) UUID userId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        identityHelper.requireAdmin(req);
        return ResponseEntity.ok(adminService.listSubscriptions(
                status, planCode, source, userId,
                PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)))));
    }

    @GetMapping("/transactions")
    public ResponseEntity<Page<PaymentTransactionResponse>> listTransactions(
            HttpServletRequest req,
            @RequestParam(required = false) PaymentMode mode,
            @RequestParam(required = false) PaymentStatus status,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        identityHelper.requireAdmin(req);
        return ResponseEntity.ok(adminService.listTransactions(
                mode, status, query, PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)))));
    }

    @GetMapping("/transactions/export")
    public ResponseEntity<String> exportTransactions(
            HttpServletRequest req,
            @RequestParam(required = false) PaymentMode mode,
            @RequestParam(required = false) PaymentStatus status,
            @RequestParam(required = false) String query) {
        identityHelper.requireAdmin(req);
        String csv = adminService.exportTransactionsCsv(mode, status, query);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"talentprep-transactions.csv\"")
                .contentType(MediaType.parseMediaType("text/csv"))
                .body(csv);
    }

    @GetMapping("/analytics")
    public ResponseEntity<Map<String, Object>> getAnalytics(
            HttpServletRequest req,
            @RequestParam(defaultValue = "30d") String range,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to) {
        identityHelper.requireAdmin(req);
        return ResponseEntity.ok(adminService.getAnalytics(range, from, to));
    }

    @GetMapping("/usage/report")
    public ResponseEntity<Map<String, Object>> getUsageCostReport(HttpServletRequest req) {
        identityHelper.requireAdmin(req);
        return ResponseEntity.ok(adminService.getUsageCostReport());
    }

    @GetMapping("/usage/records")
    public ResponseEntity<Page<AiUsageRecordResponse>> listUsageRecords(
            HttpServletRequest req,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        identityHelper.requireAdmin(req);
        return ResponseEntity.ok(adminService.listUsageRecords(
                PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)))));
    }

    @GetMapping("/webhooks")
    public ResponseEntity<Page<WebhookEvent>> listWebhookEvents(
            HttpServletRequest req,
            @RequestParam(required = false) com.talentprep.payment.entity.enums.WebhookProcessingStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        identityHelper.requireAdmin(req);
        return ResponseEntity.ok(adminService.listWebhookEvents(
                status, PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)))));
    }

    @PostMapping("/webhooks/{webhookEventId}/retry")
    public ResponseEntity<WebhookEvent> retryWebhookEvent(
            HttpServletRequest req,
            @PathVariable UUID webhookEventId) {
        identityHelper.requireAdmin(req);
        return ResponseEntity.ok(webhookService.retryWebhookEventManually(webhookEventId));
    }

    @GetMapping("/jobs")
    public ResponseEntity<Page<ScheduledJobExecution>> listJobs(
            HttpServletRequest req,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        identityHelper.requireAdmin(req);
        return ResponseEntity.ok(adminService.listJobExecutions(
                PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)))));
    }

    @PostMapping("/jobs/{jobName}/trigger")
    public ResponseEntity<Map<String, Object>> triggerJob(
            HttpServletRequest req,
            @PathVariable String jobName) {
        identityHelper.requireAdmin(req);
        int processed = switch (jobName.toUpperCase()) {
            case "OUTBOX_DELIVERY" -> outboxService.deliverPendingBatch();
            case "USAGE_BATCH_SCHEDULING" -> usageJobSchedulingService.createAndScheduleBatches();
            case "USAGE_BATCH_PROCESSING" -> usageJobSchedulingService.processDueBatches();
            case "USAGE_RECONCILIATION" -> usageJobSchedulingService.reconcileUsageAndBatches();
            case "AI_TOKEN_COST_CALCULATION" -> usageJobSchedulingService.createAndScheduleBatches()
                    + usageJobSchedulingService.processDueBatches();
            case "PAYMENT_RECONCILIATION" -> reconciliationService.reconcilePendingOrders();
            case "SUBSCRIPTION_EXPIRATION" -> subscriptionService.expireElapsedSubscriptions();
            case "WEBHOOK_RETRY_RECOVERY" -> webhookService.retryScheduledWebhooks();
            case "DAILY_USAGE_AGGREGATION" -> usageService.aggregateDailyUsage(LocalDate.now(ZoneOffset.UTC));
            default -> throw new IllegalArgumentException("Unknown jobName: " + jobName);
        };
        return ResponseEntity.ok(Map.of("jobName", jobName.toUpperCase(), "processedCount", processed));
    }

    @GetMapping("/plans")
    public ResponseEntity<List<PlanResponse>> listAllPlans(HttpServletRequest req) {
        identityHelper.requireAdmin(req);
        return ResponseEntity.ok(planService.getAllPlans());
    }

    @PutMapping("/plans/{planCode}")
    public ResponseEntity<PlanResponse> updatePlan(
            HttpServletRequest req,
            @PathVariable PlanCode planCode,
            @Valid @RequestBody AdminUpdatePlanRequest body) {
        AuthenticatedUser admin = identityHelper.requireAdmin(req);
        PlanResponse updated = planService.updatePlan(planCode, body);
        adminService.recordPlanUpdateAudit(admin.userId(), admin.email(), planCode, body);
        return ResponseEntity.ok(updated);
    }

    @GetMapping("/audit-logs")
    public ResponseEntity<Page<AdminAuditLog>> listAuditLogs(
            HttpServletRequest req,
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) UUID targetUserId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size) {
        identityHelper.requireAdmin(req);
        return ResponseEntity.ok(adminService.listAuditLogs(
                query, action, targetUserId, PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)))));
    }

    @GetMapping("/settings")
    public ResponseEntity<Map<String, Object>> getSettings(HttpServletRequest req) {
        identityHelper.requireAdmin(req);
        return ResponseEntity.ok(adminService.getPlatformSettings());
    }

    @PutMapping("/settings")
    public ResponseEntity<Map<String, Object>> updateSettings(
            HttpServletRequest req,
            @RequestBody Map<String, Object> updates) {
        AuthenticatedUser admin = identityHelper.requireAdmin(req);
        return ResponseEntity.ok(adminService.updatePlatformSettings(admin.userId(), admin.email(), updates));
    }
}
