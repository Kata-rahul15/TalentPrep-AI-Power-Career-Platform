package com.talentprep.payment.entity;

import com.talentprep.payment.entity.enums.CostStatus;
import com.talentprep.payment.entity.enums.UsageBatchStatus;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ai_usage_records")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AiUsageRecord {

    @Id
    private UUID id;

    @Column(name = "usage_id", nullable = false, unique = true, length = 150)
    private String usageId;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "source_service", nullable = false, length = 60)
    private String sourceService;

    @Column(name = "feature_name", nullable = false, length = 80)
    private String featureName;

    @Column(name = "operation_name", nullable = false, length = 80)
    private String operationName;

    @Column(name = "request_id", length = 150)
    private String requestId;

    @Column(name = "session_id", length = 150)
    private String sessionId;

    @Column(name = "interview_id", length = 150)
    private String interviewId;

    @Column(name = "answer_id", length = 150)
    private String answerId;

    @Column(name = "question_id", length = 150)
    private String questionId;

    @Column(name = "evaluation_task_id", length = 150)
    private String evaluationTaskId;

    @Column(name = "resume_id", length = 150)
    private String resumeId;

    @Column(nullable = false, length = 50)
    private String provider;

    @Column(nullable = false, length = 120)
    private String model;

    @Column(name = "input_tokens", nullable = false)
    @Builder.Default
    private Long inputTokens = 0L;

    @Column(name = "output_tokens", nullable = false)
    @Builder.Default
    private Long outputTokens = 0L;

    @Column(name = "cached_input_tokens", nullable = false)
    @Builder.Default
    private Long cachedInputTokens = 0L;

    @Column(name = "other_tokens", nullable = false)
    @Builder.Default
    private Long otherTokens = 0L;

    @Column(name = "total_tokens", nullable = false)
    @Builder.Default
    private Long totalTokens = 0L;

    @Column(name = "token_breakdown", columnDefinition = "TEXT")
    private String tokenBreakdown;

    @Column(name = "call_succeeded", nullable = false)
    @Builder.Default
    private boolean callSucceeded = true;

    @Column(name = "input_cost", precision = 18, scale = 8)
    private BigDecimal inputCost;

    @Column(name = "output_cost", precision = 18, scale = 8)
    private BigDecimal outputCost;

    @Column(name = "cached_input_cost", precision = 18, scale = 8)
    private BigDecimal cachedInputCost;

    @Column(name = "other_cost", precision = 18, scale = 8)
    private BigDecimal otherCost;

    @Column(name = "cost_amount", precision = 18, scale = 8)
    private BigDecimal costAmount;

    @Column(name = "cost_currency", length = 10)
    @Builder.Default
    private String costCurrency = "USD";

    @Column(name = "pricing_version", length = 50)
    private String pricingVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "cost_status", nullable = false, length = 30)
    @Builder.Default
    private CostStatus costStatus = CostStatus.PENDING;

    @Column(name = "calculation_status", nullable = false, length = 30)
    @Builder.Default
    private String calculationStatus = "PENDING";

    @Column(name = "calculation_timestamp")
    private Instant calculationTimestamp;

    @Column(name = "request_duration_ms")
    private Long requestDurationMs;

    @Column(name = "metadata_source", length = 40)
    private String metadataSource;

    @Column(name = "batch_id", length = 100)
    private String batchId;

    @Enumerated(EnumType.STRING)
    @Column(name = "batch_status", nullable = false, length = 30)
    @Builder.Default
    private UsageBatchStatus batchStatus = UsageBatchStatus.RECEIVED;

    @Column(name = "ledger_posted", nullable = false)
    @Builder.Default
    private boolean ledgerPosted = false;

    @Column(name = "usage_timestamp", nullable = false)
    private Instant usageTimestamp;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        if (id == null) id = UUID.randomUUID();
        if (calculationStatus == null || calculationStatus.isBlank()) calculationStatus = "PENDING";
        if (batchStatus == null) batchStatus = UsageBatchStatus.RECEIVED;
        if (otherTokens == null) otherTokens = 0L;
        if (totalTokens == null) totalTokens = 0L;
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }
}
