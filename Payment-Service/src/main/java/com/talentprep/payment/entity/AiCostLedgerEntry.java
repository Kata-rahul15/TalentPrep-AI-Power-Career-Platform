package com.talentprep.payment.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_cost_ledger",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_ai_cost_ledger_usage_id", columnNames = {"usage_id"})
        })
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AiCostLedgerEntry {

    @Id
    private UUID id;

    @Column(name = "usage_id", nullable = false, unique = true, length = 150)
    private String usageId;

    @Column(name = "batch_id", nullable = false, length = 100)
    private String batchId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "source_service", nullable = false, length = 60)
    private String sourceService;

    @Column(name = "feature_name", nullable = false, length = 80)
    private String featureName;

    @Column(name = "operation_name", nullable = false, length = 80)
    private String operationName;

    @Column(nullable = false, length = 50)
    private String provider;

    @Column(nullable = false, length = 120)
    private String model;

    @Column(name = "input_tokens", nullable = false)
    private Long inputTokens;

    @Column(name = "output_tokens", nullable = false)
    private Long outputTokens;

    @Column(name = "cached_input_tokens", nullable = false)
    private Long cachedInputTokens;

    @Column(name = "other_tokens", nullable = false)
    @Builder.Default
    private Long otherTokens = 0L;

    @Column(name = "total_tokens", nullable = false)
    private Long totalTokens;

    @Column(name = "input_cost", precision = 18, scale = 8)
    private BigDecimal inputCost;

    @Column(name = "output_cost", precision = 18, scale = 8)
    private BigDecimal outputCost;

    @Column(name = "cached_input_cost", precision = 18, scale = 8)
    private BigDecimal cachedInputCost;

    @Column(name = "other_cost", precision = 18, scale = 8)
    private BigDecimal otherCost;

    @Column(name = "total_cost", precision = 18, scale = 8)
    private BigDecimal totalCost;

    @Column(length = 10)
    private String currency;

    @Column(name = "pricing_version", length = 50)
    private String pricingVersion;

    @Column(name = "ledger_status", nullable = false, length = 30)
    private String ledgerStatus;

    @Column(name = "usage_timestamp", nullable = false)
    private Instant usageTimestamp;

    @Column(name = "posted_at", nullable = false)
    private Instant postedAt;

    @PrePersist
    void onCreate() {
        if (id == null) id = UUID.randomUUID();
        if (otherTokens == null) otherTokens = 0L;
        if (postedAt == null) postedAt = Instant.now();
    }
}
