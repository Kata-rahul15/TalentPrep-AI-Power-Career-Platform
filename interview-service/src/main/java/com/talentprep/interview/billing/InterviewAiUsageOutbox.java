package com.talentprep.interview.billing;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "interview_ai_usage_outbox")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class InterviewAiUsageOutbox {

    @Id
    private UUID id;

    @Column(name = "usage_id", nullable = false, unique = true, length = 150)
    private String usageId;

    @Column(name = "source_service", nullable = false, length = 60)
    @Builder.Default
    private String sourceService = "INTERVIEW_SERVICE";

    @Column(name = "user_id", nullable = false)
    private UUID userId;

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

    @Column(name = "feature_name", nullable = false, length = 80)
    @Builder.Default
    private String featureName = "AI_INTERVIEW";

    @Column(name = "operation_name", nullable = false, length = 80)
    private String operationName;

    @Column(name = "request_id", length = 150)
    private String requestId;

    @Column(nullable = false, length = 50)
    private String provider;

    @Column(nullable = false, length = 120)
    private String model;

    @Column(name = "input_tokens", nullable = false)
    private long inputTokens;

    @Column(name = "output_tokens", nullable = false)
    private long outputTokens;

    @Column(name = "cached_input_tokens", nullable = false)
    private long cachedInputTokens;

    @Column(name = "other_tokens", nullable = false)
    @Builder.Default
    private long otherTokens = 0L;

    @Column(name = "total_tokens", nullable = false)
    @Builder.Default
    private long totalTokens = 0L;

    @Column(name = "token_breakdown", columnDefinition = "TEXT")
    private String tokenBreakdown;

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

    @Column(name = "calculation_status", nullable = false, length = 30)
    @Builder.Default
    private String calculationStatus = "PENDING";

    @Column(name = "calculation_timestamp")
    private Instant calculationTimestamp;

    @Column(name = "request_duration_ms")
    private Long requestDurationMs;

    @Column(name = "metadata_source", length = 40)
    private String metadataSource;

    @Column(name = "call_succeeded", nullable = false)
    private boolean callSucceeded;

    @Column(name = "usage_timestamp", nullable = false)
    private Instant usageTimestamp;

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "PENDING";

    @Column(nullable = false)
    @Builder.Default
    private int attempts = 0;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Column(name = "last_error", columnDefinition = "TEXT")
    private String lastError;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (id == null) id = UUID.randomUUID();
        if (sourceService == null || sourceService.isBlank()) sourceService = "INTERVIEW_SERVICE";
        if (featureName == null || featureName.isBlank()) featureName = "AI_INTERVIEW";
        if (calculationStatus == null || calculationStatus.isBlank()) calculationStatus = "PENDING";
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        if (nextAttemptAt == null) nextAttemptAt = now;
    }
}
