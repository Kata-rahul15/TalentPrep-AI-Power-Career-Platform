package com.talentprep.payment.controller;

import com.talentprep.payment.entity.enums.PaymentProvider;
import com.talentprep.payment.entity.enums.WebhookProcessingStatus;
import com.talentprep.payment.service.PaymentWebhookService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/payments/webhooks")
public class WebhookController {

    private final PaymentWebhookService webhookService;

    public WebhookController(PaymentWebhookService webhookService) {
        this.webhookService = webhookService;
    }

    @PostMapping("/razorpay")
    public ResponseEntity<Map<String, Object>> handleRazorpayWebhook(
            @RequestBody String rawPayload,
            @RequestHeader(name = "X-Razorpay-Signature", required = false) String signature,
            @RequestHeader(name = "X-Razorpay-Event-Id", required = false) String eventId) {
        WebhookProcessingStatus status = webhookService.processWebhook(
                PaymentProvider.RAZORPAY, rawPayload, signature, eventId);
        return ResponseEntity.ok(Map.of("status", status.name()));
    }

    @PostMapping("/dummy")
    public ResponseEntity<Map<String, Object>> handleDummyWebhook(
            @RequestBody String rawPayload,
            @RequestHeader(name = "X-Dummy-Signature", required = false) String signature,
            @RequestHeader(name = "X-Dummy-Event-Id", required = false) String eventId) {
        WebhookProcessingStatus status = webhookService.processWebhook(
                PaymentProvider.DUMMY, rawPayload, signature, eventId);
        return ResponseEntity.ok(Map.of("status", status.name()));
    }
}
