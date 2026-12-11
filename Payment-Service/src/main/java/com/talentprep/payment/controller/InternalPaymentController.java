package com.talentprep.payment.controller;

import com.talentprep.payment.dto.internal.*;
import com.talentprep.payment.service.QuotaService;
import com.talentprep.payment.service.SubscriptionService;
import com.talentprep.payment.service.UsageIngestionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/internal/payments")
public class InternalPaymentController {

    private final UsageIngestionService usageService;
    private final SubscriptionService subscriptionService;
    private final QuotaService quotaService;

    public InternalPaymentController(
            UsageIngestionService usageService,
            SubscriptionService subscriptionService,
            QuotaService quotaService) {
        this.usageService = usageService;
        this.subscriptionService = subscriptionService;
        this.quotaService = quotaService;
    }

    @PostMapping("/usage")
    public ResponseEntity<Map<String, Object>> ingestUsage(@Valid @RequestBody IngestUsageRequest request) {
        UsageIngestionResponse res = usageService.ingestSingle(request);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of(
                "usageId", request.usageId(),
                "status", res.duplicateCount() > 0 ? "DUPLICATE" : "ACCEPTED"
        ));
    }

    @PostMapping("/usage/batch")
    public ResponseEntity<UsageIngestionResponse> ingestUsageBatch(@Valid @RequestBody BatchUsageRequest request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(usageService.ingestBatch(request));
    }

    @GetMapping("/entitlements/{userId}")
    public ResponseEntity<EntitlementSnapshotResponse> getEntitlement(@PathVariable UUID userId) {
        return ResponseEntity.ok(subscriptionService.getEffectiveEntitlement(userId));
    }

    @PostMapping("/quotas/reserve")
    public ResponseEntity<QuotaReservationResponse> reserveQuota(@Valid @RequestBody ReserveQuotaRequest request) {
        return ResponseEntity.ok(quotaService.reserveQuota(request));
    }

    @PostMapping("/quotas/consume")
    public ResponseEntity<QuotaReservationResponse> consumeQuota(@Valid @RequestBody FinalizeQuotaRequest request) {
        return ResponseEntity.ok(quotaService.consumeQuota(request));
    }

    @PostMapping("/quotas/release")
    public ResponseEntity<QuotaReservationResponse> releaseQuota(@Valid @RequestBody FinalizeQuotaRequest request) {
        return ResponseEntity.ok(quotaService.releaseQuota(request));
    }
}
