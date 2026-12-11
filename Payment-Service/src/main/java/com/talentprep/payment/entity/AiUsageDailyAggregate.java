package com.talentprep.payment.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "ai_usage_daily_aggregates",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_ai_daily_agg", columnNames = {"usage_date", "user_id", "source_service", "provider", "model"})
        })
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AiUsageDailyAggregate {

    @Id
    private UUID id;

    @Column(name = "usage_date", nullable = false)
    private LocalDate usageDate;

    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "source_service", nullable = false, length = 60)
    private String sourceService;

    @Column(nullable = false, length = 50)
    private String provider;

    @Column(nullable = false, length = 120)
    private String model;

    @Column(name = "total_requests", nullable = false)
    @Builder.Default
    private Long totalRequests = 0L;

    @Column(name = "total_input_tokens", nullable = false)
    @Builder.Default
    private Long totalInputTokens = 0L;

    @Column(name = "total_output_tokens", nullable = false)
    @Builder.Default
    private Long totalOutputTokens = 0L;

    @Column(name = "total_cached_input_tokens", nullable = false)
    @Builder.Default
    private Long totalCachedInputTokens = 0L;

    @Column(name = "total_cost_amount", nullable = false, precision = 18, scale = 8)
    @Builder.Default
    private BigDecimal totalCostAmount = BigDecimal.ZERO;

    @Column(name = "cost_currency", nullable = false, length = 10)
    @Builder.Default
    private String costCurrency = "USD";

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        if (id == null) id = UUID.randomUUID();
        if (updatedAt == null) updatedAt = Instant.now();
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }
}
