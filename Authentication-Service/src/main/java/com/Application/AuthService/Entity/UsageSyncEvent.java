package com.Application.AuthService.Entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;

@Entity
@Table(name = "auth_usage_sync_events")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UsageSyncEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false, unique = true, length = 150)
    private String eventId;

    @Column(name = "batch_id", length = 100)
    private String batchId;

    @Column(name = "user_id", nullable = false, length = 100)
    private String userId;

    @Column(name = "plan_code", length = 50)
    private String planCode;

    @Column(name = "delta_requests", nullable = false)
    private Long deltaRequests;

    @Column(name = "delta_input_tokens", nullable = false)
    private Long deltaInputTokens;

    @Column(name = "delta_output_tokens", nullable = false)
    private Long deltaOutputTokens;

    @Column(name = "delta_cached_tokens", nullable = false)
    private Long deltaCachedTokens;

    @Column(name = "delta_cost_usd", precision = 18, scale = 8)
    private BigDecimal deltaCostUsd;

    @Column(length = 10)
    private String currency;

    @Column(name = "processed_at", nullable = false)
    private Timestamp processedAt;

    @PrePersist
    void onCreate() {
        if (processedAt == null) {
            processedAt = Timestamp.from(Instant.now());
        }
    }
}
