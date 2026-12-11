package com.talentprep.payment.entity;

import com.talentprep.payment.entity.enums.UsageBatchStatus;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "usage_batches",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_usage_batches_batch_id", columnNames = {"batch_id"})
        })
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UsageBatch {

    @Id
    private UUID id;

    @Column(name = "batch_id", nullable = false, unique = true, length = 100)
    private String batchId;

    @Column(name = "source_service", nullable = false, length = 60)
    private String sourceService;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    @Builder.Default
    private UsageBatchStatus status = UsageBatchStatus.SCHEDULED;

    @Column(name = "record_count", nullable = false)
    @Builder.Default
    private Integer recordCount = 0;

    @Column(name = "successful_records", nullable = false)
    @Builder.Default
    private Integer successfulRecords = 0;

    @Column(name = "failed_records", nullable = false)
    @Builder.Default
    private Integer failedRecords = 0;

    @Column(nullable = false)
    @Builder.Default
    private Integer attempts = 0;

    @Column(name = "max_attempts", nullable = false)
    @Builder.Default
    private Integer maxAttempts = 5;

    @Column(name = "scheduled_at", nullable = false)
    private Instant scheduledAt;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "locked_by", length = 120)
    private String lockedBy;

    @Column(name = "lease_until")
    private Instant leaseUntil;

    @Column(name = "last_error", columnDefinition = "TEXT")
    private String lastError;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        if (id == null) id = UUID.randomUUID();
        Instant now = Instant.now();
        if (scheduledAt == null) scheduledAt = now;
        if (nextAttemptAt == null) nextAttemptAt = now;
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }
}
