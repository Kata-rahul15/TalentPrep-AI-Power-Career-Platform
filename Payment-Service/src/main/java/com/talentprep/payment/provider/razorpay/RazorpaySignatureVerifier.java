package com.talentprep.payment.provider.razorpay;

import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Component
public class RazorpaySignatureVerifier {

    private static final String HMAC_SHA256 = "HmacSHA256";

    public boolean verifyCheckoutSignature(String orderId, String paymentId, String suppliedSignature, String keySecret) {
        if (isBlank(orderId) || isBlank(paymentId) || isBlank(suppliedSignature) || isBlank(keySecret)) {
            return false;
        }
        String payload = orderId.trim() + "|" + paymentId.trim();
        String expected = hmacSha256Hex(payload, keySecret.trim());
        return constantTimeEquals(expected, suppliedSignature.trim());
    }

    public boolean verifyWebhookSignature(String rawPayload, String suppliedSignature, String webhookSecret) {
        if (rawPayload == null || isBlank(suppliedSignature) || isBlank(webhookSecret)) {
            return false;
        }
        String expected = hmacSha256Hex(rawPayload, webhookSecret.trim());
        return constantTimeEquals(expected, suppliedSignature.trim());
    }

    public String hmacSha256Hex(String payload, String secret) {
        try {
            Mac mac = Mac.getInstance(HMAC_SHA256);
            SecretKeySpec keySpec = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_SHA256);
            mac.init(keySpec);
            byte[] rawHmac = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return toHex(rawHmac);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256 signature", ex);
        }
    }

    public String sha256Hex(String payload) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((payload == null ? "" : payload).getBytes(StandardCharsets.UTF_8));
            return toHex(hash);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to compute SHA-256 hash", ex);
        }
    }

    private boolean constantTimeEquals(String expected, String actual) {
        return MessageDigest.isEqual(
                expected.toLowerCase().getBytes(StandardCharsets.UTF_8),
                actual.toLowerCase().getBytes(StandardCharsets.UTF_8));
    }

    private String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    private boolean isBlank(String val) {
        return val == null || val.isBlank();
    }
}
